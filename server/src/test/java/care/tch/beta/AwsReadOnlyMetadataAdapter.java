package care.tch.beta;

import java.time.Clock;
import java.util.List;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.secretsmanager.model.DescribeSecretRequest;
import software.amazon.awssdk.services.secretsmanager.model.ListSecretVersionIdsRequest;
import static care.tch.beta.BoundedCredentialProviders.*;
import static care.tch.beta.CredentialMetadataAdapter.*;
import static care.tch.beta.CredentialRecoveryPlan.*;

/** Test-only SDK translation. The injected client is owned by the fixture; no runtime client factory. */
final class AwsReadOnlyMetadataAdapter implements Transport {
    private final Binding approved;
    private final SecretsManagerClient client;
    private final Clock clock;

    AwsReadOnlyMetadataAdapter(Binding approved, SecretsManagerClient client, Clock clock) {
        if (approved == null || client == null || clock == null) throw unavailable();
        this.approved = approved; this.client = client; this.clock = clock;
    }

    public Description describe(DescribeRequest request, CallContext context) throws Exception {
        try {
            context.check(); requireSecret(request.secretId()); var started = clock.instant(); var remaining = context.remaining();
            var response = client.describeSecret(DescribeSecretRequest.builder().secretId(request.secretId())
                .overrideConfiguration(config -> config.apiCallTimeout(remaining).apiCallAttemptTimeout(remaining)).build());
            context.check(); requireSecret(response.arn());
            // CreatedDate/LastChangedDate describe the resource, not measurement freshness.
            return new Description(response.arn(), response.deletedDate(), response.versionIdsToStages(), started);
        } catch (Exception failure) { preserveInterrupt(failure); throw unavailable(); }
    }

    public VersionPage listVersions(ListRequest request, CallContext context) throws Exception {
        try {
            context.check(); requireSecret(request.secretId());
            String token = request.nextToken();
            if (!request.includeDeprecated() || request.maxResults() != 100 || token != null
                && (token.isEmpty() || token.length() > 4096 || token.chars().anyMatch(Character::isISOControl))) throw unavailable();
            var started = clock.instant(); var remaining = context.remaining();
            var response = client.listSecretVersionIds(ListSecretVersionIdsRequest.builder().secretId(request.secretId())
                .includeDeprecated(true).maxResults(100).nextToken(token)
                .overrideConfiguration(config -> config.apiCallTimeout(remaining).apiCallAttemptTimeout(remaining)).build());
            context.check(); requireSecret(response.arn());
            if (response.versions().size() > 100) throw unavailable();
            List<String> ids = response.versions().stream().map(version -> version.versionId()).toList();
            return new VersionPage(response.arn(), ids, response.nextToken(), started);
        } catch (Exception failure) { preserveInterrupt(failure); throw unavailable(); }
    }

    private void requireSecret(String arn) { if (!approved.secretArn().equals(arn)) throw unavailable(); }
    private static void preserveInterrupt(Exception failure) {
        // SDK interruption may be wrapped; retain the flag without returning the cause or its diagnostics.
        Throwable cause = failure;
        for (int depth = 0; cause != null && depth < 8; depth++, cause = cause.getCause()) {
            if (cause instanceof InterruptedException) { Thread.currentThread().interrupt(); break; }
        }
    }
    private static IllegalStateException unavailable() { return new IllegalStateException("Read-only metadata unavailable"); }
    @Override public String toString() { return "AwsReadOnlyMetadataAdapter[redacted]"; }
}
