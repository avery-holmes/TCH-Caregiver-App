package care.tch.beta.operations;

import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("shared-session")
@ConditionalOnProperty(name = "tch.readiness.enabled", havingValue = "true")
public class ReadinessController {
    private final ReadinessProbe probe;
    public ReadinessController(ReadinessProbe probe) { this.probe = probe; }
    @GetMapping("/internal/ready")
    public ResponseEntity<Map<String, String>> ready() {
        boolean ready = probe.ready();
        return ResponseEntity.status(ready ? 200 : 503).body(Map.of("status", ready ? "ready" : "not-ready"));
    }
}
