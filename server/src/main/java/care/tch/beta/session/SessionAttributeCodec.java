package care.tch.beta.session;

import care.tch.beta.AccountStore.Caregiver;
import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.core.convert.ConversionService;
import org.springframework.core.convert.TypeDescriptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.DefaultCsrfToken;

/** Versioned allowlist for explicitly enabled shared sessions; no JDK/polymorphic decoder. */
public final class SessionAttributeCodec implements ConversionService {
    private final Function<UUID, Caregiver> accounts;
    private final ObjectMapper json = new ObjectMapper(JsonFactory.builder()
        .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(4).maxStringLength(512).maxNumberLength(10).build())
        .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    public SessionAttributeCodec(Function<UUID, Caregiver> accounts) { this.accounts = accounts; }

    public byte[] encode(Object value) {
        try {
            var output = json.createObjectNode().put("version", 1);
            if (value instanceof SecurityContext context && context.getAuthentication() instanceof UsernamePasswordAuthenticationToken auth
                    && auth.isAuthenticated() && auth.getPrincipal() instanceof Caregiver account) {
                output.put("kind", "actor").put("id", account.id().toString());
            } else if (value instanceof CsrfToken csrf && "X-CSRF-TOKEN".equals(csrf.getHeaderName()) && "_csrf".equals(csrf.getParameterName()) && validToken(csrf.getToken())) {
                output.put("kind", "csrf").put("token", csrf.getToken());
            } else { throw invalid(); }
            return json.writeValueAsBytes(output);
        } catch (Exception failure) { throw invalid(); }
    }

    public Object decode(byte[] bytes) {
        try {
            if (bytes == null || bytes.length == 0 || bytes.length > 4096) throw invalid();
            JsonNode input = json.readTree(bytes);
            if (!input.isObject() || !input.path("version").isInt() || input.path("version").intValue() != 1) throw invalid();
            if ("actor".equals(input.path("kind").textValue())) {
                shape(input, Set.of("version", "kind", "id"));
                String text = input.path("id").textValue();
                UUID id = UUID.fromString(text);
                if (!id.toString().equals(text)) throw invalid();
                Caregiver account = accounts.apply(id);
                if (account == null || !id.equals(account.id()) || !account.passwordHash().isEmpty()) throw invalid();
                var context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(account, null, account.getAuthorities()));
                return context;
            }
            if ("csrf".equals(input.path("kind").textValue())) {
                shape(input, Set.of("version", "kind", "token"));
                String token = input.path("token").textValue();
                if (!validToken(token)) throw invalid();
                return new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", token);
            }
            throw invalid();
        } catch (Exception failure) { throw invalid(); }
    }

    private static boolean validToken(String value) { return value != null && value.matches("[A-Za-z0-9._~-]{1,256}"); }
    private static void shape(JsonNode node, Set<String> keys) {
        if (node.size() != keys.size()) throw invalid();
        node.fieldNames().forEachRemaining(name -> { if (!keys.contains(name)) throw invalid(); });
    }
    private static IllegalArgumentException invalid() { return new IllegalArgumentException("Unsupported or invalid session attribute"); }

    // Implement directly so conversion failures never wrap/log a source object's
    // toString(), which could include the pre-projection principal's password hash.
    @Override public boolean canConvert(Class<?> source, Class<?> target) {
        return source != null && ((target == byte[].class && (SecurityContext.class.isAssignableFrom(source) || CsrfToken.class.isAssignableFrom(source)))
            || (source == byte[].class && target == Object.class));
    }
    @Override public boolean canConvert(TypeDescriptor source, TypeDescriptor target) {
        return source != null && canConvert(source.getType(), target.getType());
    }
    @Override public <T> T convert(Object source, Class<T> target) {
        if (target == byte[].class) return target.cast(encode(source));
        if (source instanceof byte[] bytes && target == Object.class) return target.cast(decode(bytes));
        throw invalid();
    }
    @Override public Object convert(Object source, TypeDescriptor from, TypeDescriptor to) { return convert(source, to.getType()); }
}
