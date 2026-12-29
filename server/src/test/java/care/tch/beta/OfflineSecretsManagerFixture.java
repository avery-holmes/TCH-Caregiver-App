package care.tch.beta;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.awscore.AwsRequest;
import software.amazon.awssdk.awscore.defaultsmode.DefaultsMode;
import software.amazon.awssdk.core.interceptor.Context;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;
import software.amazon.awssdk.core.interceptor.ExecutionInterceptor;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.http.ExecutableHttpRequest;
import software.amazon.awssdk.http.HttpExecuteRequest;
import software.amazon.awssdk.http.HttpExecuteResponse;
import software.amazon.awssdk.http.SdkHttpClient;
import software.amazon.awssdk.http.SdkHttpResponse;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.retries.StandardRetryStrategy;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import static care.tch.beta.CredentialRecoveryPlan.*;

/** Real SDK serializers/signing/models, replaced HTTP engine. No socket/DNS/credential-chain code. */
final class OfflineSecretsManagerFixture implements AutoCloseable {
    static final String TOKEN = "opaque +/=\"provider-page";
    private final ObjectMapper json = new ObjectMapper();
    private final Intent intent;
    final List<Request> requests = new CopyOnWriteArrayList<>();
    final List<Duration> callTimeouts = new CopyOnWriteArrayList<>();
    final List<Duration> attemptTimeouts = new CopyOnWriteArrayList<>();
    final SecretsManagerClient client;
    volatile String fault = "";
    record Request(String target, JsonNode body) { @Override public String toString() { return "Request[redacted]"; } }

    OfflineSecretsManagerFixture(Intent intent) {
        this.intent = intent;
        client = SecretsManagerClient.builder().region(Region.US_EAST_1).defaultsMode(DefaultsMode.STANDARD)
            .endpointOverride(URI.create("http://127.0.0.1:9")).dualstackEnabled(false).fipsEnabled(false)
            .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("AKIDTCHOFFLINETESTONLY", "fictional-offline-signing-material-only")))
            .httpClient(new OfflineHttp())
            .overrideConfiguration(config -> config.retryStrategy(StandardRetryStrategy.builder().maxAttempts(1).build())
                .apiCallTimeout(Duration.ofSeconds(2)).apiCallAttemptTimeout(Duration.ofSeconds(2))
                .addExecutionInterceptor(new ExecutionInterceptor() {
                    public void beforeExecution(Context.BeforeExecution context, ExecutionAttributes attributes) {
                        var overrides = ((AwsRequest) context.request()).overrideConfiguration().orElseThrow();
                        callTimeouts.add(overrides.apiCallTimeout().orElseThrow()); attemptTimeouts.add(overrides.apiCallAttemptTimeout().orElseThrow());
                    }
                })).build();
    }
    private final class OfflineHttp implements SdkHttpClient {
        public ExecutableHttpRequest prepareRequest(HttpExecuteRequest request) {
            return new ExecutableHttpRequest() {
                private volatile boolean aborted;
                public HttpExecuteResponse call() throws IOException {
                    if (aborted || !"127.0.0.1".equals(request.httpRequest().host()) || request.httpRequest().port() != 9
                        || !"http".equals(request.httpRequest().protocol()) || !request.httpRequest().method().name().equals("POST")) throw new IOException("Offline fixture rejected");
                    String target = request.httpRequest().firstMatchingHeader("X-Amz-Target").orElseThrow();
                    if (!List.of("secretsmanager.DescribeSecret", "secretsmanager.ListSecretVersionIds").contains(target)) throw new IOException("Offline operation rejected");
                    byte[] input;
                    try (var stream = request.contentStreamProvider().orElseThrow().newStream()) { input = stream.readNBytes(8193); }
                    if (input.length > 8192) throw new IOException("Offline fixture request limit");
                    var body = json.readTree(input); requests.add(new Request(target, body));
                    byte[] output = response(target, body);
                    if (output.length > 65536) throw new IOException("Offline fixture response limit");
                    return HttpExecuteResponse.builder().response(SdkHttpResponse.builder().statusCode(fault.equals("throttled") ? 429 : 200)
                        .putHeader("Content-Type", "application/x-amz-json-1.1").build())
                        .responseBody(AbortableInputStream.create(new ByteArrayInputStream(output))).build();
                }
                public void abort() { aborted = true; }
            };
        }
        public void close() { }
    }
    private byte[] response(String target, JsonNode input) throws IOException {
        if (fault.equals("throttled")) return json.writeValueAsBytes(java.util.Map.of("__type", "ThrottlingException", "message", "fictional-private-provider-diagnostic"));
        var root = json.createObjectNode().put("ARN", fault.equals("wrong-arn") ? "unapproved-arn" : intent.binding().secretArn()).put("Name", "fictional-metadata-test");
        if (target.endsWith("DescribeSecret")) {
            root.put("CreatedDate", 1).put("LastChangedDate", 2).put("RotationEnabled", false);
            root.putArray("Tags").addObject().put("Key", "fixture").put("Value", "fictional-only");
            var stages = root.putObject("VersionIdsToStages");
            stages.putArray(intent.expectedCurrent().toString()).add("AWSCURRENT"); stages.putArray(intent.pendingVersion().toString()).add("AWSPENDING");
            if (fault.equals("deleted")) root.put("DeletedDate", 3);
            if (fault.equals("missing-stages")) root.remove("VersionIdsToStages");
        } else {
            boolean second = input.hasNonNull("NextToken");
            var version = root.putArray("Versions").addObject().put("VersionId", (second && !fault.equals("missing-pin") ? intent.pendingVersion() : intent.expectedCurrent()).toString());
            version.put("CreatedDate", 1).put("LastAccessedDate", 2); version.putArray("VersionStages").add(second ? "AWSPENDING" : "AWSCURRENT");
            version.putArray("KmsKeyIds").add("fictional-key-metadata");
            if (!second) root.put("NextToken", TOKEN);
            if (fault.equals("empty-last-page") && second) root.putArray("Versions");
            if (fault.equals("oversized-page")) {
                var versions = (com.fasterxml.jackson.databind.node.ArrayNode) root.get("Versions");
                for (int index = 0; index < 100; index++) versions.addObject().put("VersionId", new java.util.UUID(0, index + 1).toString());
            }
        }
        if (fault.equals("missing-arn")) root.remove("ARN");
        return json.writeValueAsBytes(root);
    }
    @Override public void close() { client.close(); }
    @Override public String toString() { return "OfflineSecretsManagerFixture[redacted]"; }
}
