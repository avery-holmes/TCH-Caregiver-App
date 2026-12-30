package care.tch.beta;

import java.io.FilterInputStream;
import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import javax.net.ssl.TrustManager;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.awscore.defaultsmode.DefaultsMode;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.http.ExecutableHttpRequest;
import software.amazon.awssdk.http.HttpExecuteRequest;
import software.amazon.awssdk.http.HttpExecuteResponse;
import software.amazon.awssdk.http.SdkHttpClient;
import software.amazon.awssdk.http.apache5.Apache5HttpClient;
import software.amazon.awssdk.http.apache5.ProxyConfiguration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.retries.StandardRetryStrategy;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import static care.tch.beta.BoundedCredentialProviders.*;
import static care.tch.beta.CredentialMetadataAdapter.*;
import static care.tch.beta.CredentialRecoveryPlan.*;

/** Native SDK HTTP/TLS rehearsal. The only constructible destination is a synthetic loopback fixture. */
final class NativeSdkMetadataFixture implements Transport, AutoCloseable {
    private final SecretsManagerClient client;
    private final SdkHttpClient http;
    private final AwsReadOnlyMetadataAdapter adapter;
    NativeSdkMetadataFixture(Binding binding, URI endpoint, TrustManager[] trust, Clock clock) {
        if (binding == null || clock == null || trust == null || trust.length == 0 || endpoint == null
            || !"https".equals(endpoint.getScheme()) || !"127.0.0.1".equals(endpoint.getHost())
            || endpoint.getPort() < 1 || endpoint.getPort() > 65535 || !"/".equals(endpoint.getRawPath())
            || endpoint.getUserInfo() != null || endpoint.getRawQuery() != null || endpoint.getFragment() != null) throw unavailable();
        var managers = trust.clone();
        var nativeHttp = Apache5HttpClient.builder().maxConnections(1).connectionAcquisitionTimeout(Duration.ofMillis(200))
            .connectionTimeout(Duration.ofMillis(500)).socketTimeout(Duration.ofMillis(500))
            .connectionTimeToLive(Duration.ofSeconds(5)).connectionMaxIdleTime(Duration.ofSeconds(1)).useIdleConnectionReaper(false)
            .httpRoutePlanner((target, context) -> {
                if (!"https".equals(target.getSchemeName()) || !"127.0.0.1".equals(target.getHostName()) || target.getPort() != endpoint.getPort()) throw new org.apache.hc.core5.http.HttpException("Fixture route rejected");
                var httpContext = org.apache.hc.client5.http.protocol.HttpClientContext.castOrCreate(context);
                httpContext.setRequestConfig(org.apache.hc.client5.http.config.RequestConfig.copy(httpContext.getRequestConfigOrDefault())
                    .setCookieSpec(org.apache.hc.client5.http.cookie.StandardCookieSpec.IGNORE).build());
                return new org.apache.hc.client5.http.HttpRoute(target, null, true);
            })
            .proxyConfiguration(ProxyConfiguration.builder().useSystemPropertyValues(false).useEnvironmentVariableValues(false).build())
            .tlsTrustManagersProvider(() -> managers.clone()).build();
        http = new SdkHttpClient() {
            public ExecutableHttpRequest prepareRequest(HttpExecuteRequest request) {
                var wire = request.httpRequest();
                if (!endpoint.equals(wire.getUri()) || !wire.method().name().equals("POST")
                    || !List.of("secretsmanager.DescribeSecret", "secretsmanager.ListSecretVersionIds")
                        .contains(wire.firstMatchingHeader("X-Amz-Target").orElse(""))) throw unavailable();
                var prepared = nativeHttp.prepareRequest(request);
                return new ExecutableHttpRequest() {
                    public HttpExecuteResponse call() throws IOException {
                        var response = prepared.call(); var body = response.responseBody().orElseThrow();
                        try {
                            var headers = response.httpResponse();
                            if (Long.parseLong(headers.firstMatchingHeader("Content-Length").orElse("0")) > 65536
                                || !headers.firstMatchingHeader("Content-Encoding").orElse("identity").equalsIgnoreCase("identity")) throw unavailable();
                            var limited = new FilterInputStream(body) {
                                private int count;
                                private void consumed(int size) throws IOException { if (size > 0 && (count += size) > 65536) throw new IOException("Metadata body limit"); }
                                public int read() throws IOException { int value = in.read(); consumed(value < 0 ? 0 : 1); return value; }
                                public int read(byte[] bytes, int offset, int length) throws IOException {
                                    int read = in.read(bytes, offset, Math.min(length, 65537 - count)); consumed(read); return read;
                                }
                                public long skip(long size) throws IOException {
                                    long skipped = 0; byte[] buffer = new byte[1024];
                                    while (skipped < size) { int read = read(buffer, 0, (int) Math.min(buffer.length, size - skipped)); if (read < 0) break; skipped += read; }
                                    return skipped;
                                }
                            };
                            return HttpExecuteResponse.builder().response(headers).responseBody(AbortableInputStream.create(limited)).build();
                        } catch (Exception failure) { body.close(); prepared.abort(); throw new IOException("Metadata response rejected"); }
                    }
                    public void abort() { prepared.abort(); }
                };
            }
            public void close() { nativeHttp.close(); }
        };
        try {
            client = SecretsManagerClient.builder().httpClient(http).endpointOverride(endpoint).region(Region.US_EAST_1)
                .defaultsMode(DefaultsMode.STANDARD).dualstackEnabled(false).fipsEnabled(false)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("AKIDTCHLOCALTESTONLY", "fictional-local-tls-signing-material")))
                .overrideConfiguration(config -> config.retryStrategy(StandardRetryStrategy.builder().maxAttempts(1).build())
                    .apiCallTimeout(Duration.ofSeconds(2)).apiCallAttemptTimeout(Duration.ofSeconds(2))).build();
            adapter = new AwsReadOnlyMetadataAdapter(binding, client, clock);
        } catch (RuntimeException failure) { http.close(); throw unavailable(); }
    }
    public Description describe(DescribeRequest request, CallContext context) throws Exception { return adapter.describe(request, context); }
    public VersionPage listVersions(ListRequest request, CallContext context) throws Exception { return adapter.listVersions(request, context); }
    @Override public void close() { try { client.close(); } finally { http.close(); } }
    private static IllegalStateException unavailable() { return new IllegalStateException("Native metadata fixture rejected"); }
    @Override public String toString() { return "NativeSdkMetadataFixture[redacted]"; }
}
