package care.tch.beta;

import care.tch.beta.AccountStore.Caregiver;
import care.tch.sessionprobe.SessionAttributeCodec;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.csrf.DefaultCsrfToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SessionAttributeCodecPreparationTest {
    final UUID id = UUID.fromString("d5d41fa5-a239-4f9c-a0b4-9372df9a3604");
    SessionAttributeCodec codec = new SessionAttributeCodec(actor -> new Caregiver(actor, "fresh@example.test", "Fictional fresh name", ""));

    @Test void contextStoresOnlyVersionAndActorIdAndRehydratesCredentialFreePrincipal() {
        var account = new Caregiver(id, "old@example.test", "Fictional old name", "fictional-sensitive-hash");
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(account, "fictional-raw-secret", account.getAuthorities()));
        byte[] bytes = codec.encode(context);
        assertThat(new String(bytes, StandardCharsets.UTF_8)).isEqualTo("{\"version\":1,\"kind\":\"actor\",\"id\":\"" + id + "\"}")
            .doesNotContain("fictional-sensitive-hash", "fictional-raw-secret", "old@example.test", "Fictional old name");
        var restored = ((SecurityContext) codec.decode(bytes)).getAuthentication();
        assertThat(restored.isAuthenticated()).isTrue();
        assertThat(restored.getCredentials()).isNull();
        Caregiver principal = (Caregiver) restored.getPrincipal();
        assertThat(principal.passwordHash()).isEmpty();
        assertThat(principal.displayName()).isEqualTo("Fictional fresh name");
        assertThat(principal.id()).isEqualTo(id);
    }

    @Test void csrfUsesExplicitRepresentationAndUnknownObjectsDoNotRenderIntoErrors() {
        var token = new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "fictional-csrf-token");
        var restored = (DefaultCsrfToken) codec.decode(codec.encode(token));
        assertThat(restored.getToken()).isEqualTo(token.getToken());
        var unknown = new Object() { @Override public String toString() { throw new AssertionError("Must not render session values"); } };
        var error = assertThrows(IllegalArgumentException.class, () -> codec.encode(unknown));
        assertThat(error.getMessage()).isEqualTo("Unsupported or invalid session attribute");
        assertThat(error.getCause()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"version\":2,\"kind\":\"csrf\",\"token\":\"fictional\"}",
        "{\"version\":1,\"kind\":\"java-class\",\"token\":\"fictional\"}",
        "{\"version\":1,\"kind\":\"csrf\",\"token\":\"fictional\",\"@class\":\"java.lang.Object\"}",
        "{\"version\":1,\"kind\":\"csrf\",\"token\":\"fictional\",\"token\":\"duplicate\"}",
        "{\"version\":1,\"kind\":\"csrf\",\"token\":\"fictional\"} {}",
        "{\"version\":1,\"kind\":\"actor\",\"id\":\"not-a-uuid\"}",
        "{\"version\":1,\"kind\":\"csrf\",\"token\":null}"
    })
    void rejectsUnreviewedOrMalformedPayloads(String payload) {
        var error = assertThrows(IllegalArgumentException.class, () -> codec.decode(payload.getBytes(StandardCharsets.UTF_8)));
        assertThat(error.getCause()).isNull();
        assertThat(error.getMessage()).isEqualTo("Unsupported or invalid session attribute");
    }

    @Test void missingMismatchedCredentialBearingOrUnavailableAccountsFailClosed() {
        var bytes = ("{\"version\":1,\"kind\":\"actor\",\"id\":\"" + id + "\"}").getBytes(StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> new SessionAttributeCodec(actor -> null).decode(bytes));
        assertThrows(IllegalArgumentException.class, () -> new SessionAttributeCodec(actor -> new Caregiver(UUID.randomUUID(), "wrong@example.test", "Fictional", "")).decode(bytes));
        assertThrows(IllegalArgumentException.class, () -> new SessionAttributeCodec(actor -> new Caregiver(actor, "wrong@example.test", "Fictional", "fictional-sensitive-hash")).decode(bytes));
        var unavailable = assertThrows(IllegalArgumentException.class, () -> new SessionAttributeCodec(actor -> { throw new IllegalStateException("fictional-internal-details"); }).decode(bytes));
        assertThat(unavailable.getMessage()).doesNotContain("fictional-internal-details");
        assertThat(unavailable.getCause()).isNull();
        assertThrows(IllegalArgumentException.class, () -> codec.decode(new byte[4097]));
    }
}
