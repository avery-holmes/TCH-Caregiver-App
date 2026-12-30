package care.tch.beta;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static care.tch.beta.BoundedCredentialProviders.*;
import static care.tch.beta.CredentialMetadataAdapter.*;
import static care.tch.beta.CredentialRecoveryPlan.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CredentialPaginationTest {
    static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");
    final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    final Intent intent = new Intent(UUID.randomUUID(), new Binding(UUID.randomUUID(), "tch_role_probe_" + "a".repeat(32), "tch_app_login_a",
        "arn:aws:secretsmanager:us-east-1:000000000000:secret:tch-probe-" + "b".repeat(32) + "-ABCDEF"), UUID.randomUUID(), UUID.randomUUID());
    class Pages implements Transport {
        final List<VersionPage> pages;
        final List<ListRequest> requests = new ArrayList<>();
        CallContext shared;
        Pages(List<VersionPage> pages) { this.pages = pages; }
        public Description describe(DescribeRequest request, CallContext context) { throw new UnsupportedOperationException(); }
        public VersionPage listVersions(ListRequest request, CallContext context) {
            if (shared == null) shared = context; else assertThat(context).isSameAs(shared);
            assertThat(request.secretId()).isEqualTo(intent.binding().secretArn()); assertThat(request.includeDeprecated()).isTrue(); assertThat(request.maxResults()).isEqualTo(100);
            requests.add(request); return pages.get(requests.size() - 1);
        }
    }
    private VersionPage page(List<String> ids, String token, int age) { return new VersionPage(intent.binding().secretArn(), ids, token, NOW.minusSeconds(age)); }
    private CredentialMetadataAdapter adapter(Transport pages) { return new CredentialMetadataAdapter(intent, pages, (request, context) -> { throw new UnsupportedOperationException(); }, clock); }

    @Test void emptyIntermediatePageAdvancesOpaqueTokenWithoutResettingContextOrFreshness() throws Exception {
        String opaque = "opaque +/=\"token";
        var pages = new Pages(List.of(page(List.of(), opaque, 12), page(List.of(intent.pendingVersion().toString()), null, 2)));
        try (var runner = new BoundedCredentialProviders(1); var budget = Budget.defaults()) {
            var version = runner.call(budget, context -> adapter(pages).version(intent.pendingRead(), context));
            assertThat(version.returned()).isEqualTo(intent.pendingRead()); assertThat(version.observedAt()).isEqualTo(NOW.minusSeconds(12));
            assertThat(pages.requests.getFirst().nextToken()).isNull(); assertThat(pages.requests.getLast().nextToken()).isEqualTo(opaque);
        }
    }
    @ParameterizedTest(name = "reject pagination {0} even if a pin has already appeared")
    @ValueSource(strings = {"token-cycle", "page-limit", "record-limit", "duplicate", "changed-arn", "oversized-token"})
    void incompleteOrIncoherentPaginationDoesNotReturnPartialSuccess(String fault) {
        String pin = intent.pendingVersion().toString();
        List<VersionPage> responses = switch (fault) {
            case "token-cycle" -> List.of(page(List.of(pin), "again", 1), page(List.of(), "again", 1));
            case "page-limit" -> List.of(page(List.of(pin), "one", 1), page(List.of(), "two", 1), page(List.of(), "three", 1));
            case "record-limit" -> {
                var first = new ArrayList<>(ids(0, 99)); first.add(pin);
                yield List.of(page(first, "one", 1), page(ids(100, 100), "two", 1), page(ids(200, 1), null, 1));
            }
            case "duplicate" -> List.of(page(List.of(pin), "one", 1), page(List.of(pin), null, 1));
            case "changed-arn" -> List.of(page(List.of(pin), "one", 1), new VersionPage("unapproved-arn", List.of(), null, NOW));
            default -> List.of(page(List.of(pin), "x".repeat(4097), 1));
        };
        var pages = new Pages(responses);
        try (var runner = new BoundedCredentialProviders(1); var budget = Budget.defaults()) {
            assertThrows(IllegalStateException.class, () -> runner.call(budget, context -> adapter(pages).version(intent.pendingRead(), context)));
            assertThat(pages.requests.size()).isLessThanOrEqualTo(3);
        }
    }

    @Test void laterPageMustFitTheOriginalMonotonicBudget() {
        var nanos = new AtomicLong();
        var pages = new Pages(List.of(page(List.of(), "one", 1), page(List.of(intent.pendingVersion().toString()), null, 1))) {
            @Override public VersionPage listVersions(ListRequest request, CallContext context) {
                var value = super.listVersions(request, context);
                nanos.addAndGet(Duration.ofSeconds(requests.size() == 1 ? 8 : 3).toNanos()); return value;
            }
        };
        try (var runner = new BoundedCredentialProviders(1); var budget = new Budget(Duration.ofSeconds(10), Duration.ofSeconds(9), nanos::get)) {
            assertThrows(IllegalStateException.class, () -> runner.call(budget, context -> adapter(pages).version(intent.pendingRead(), context)));
            assertThat(pages.requests).hasSize(2);
        }
    }
    private List<String> ids(int start, int count) { return IntStream.range(start, start + count).mapToObj(value -> new UUID(0, value + 1).toString()).toList(); }
}
