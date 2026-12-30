package care.tch.beta;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import static care.tch.beta.BoundedCredentialProviders.*;
import static care.tch.beta.CredentialEvidenceCollector.*;
import static care.tch.beta.CredentialRecoveryPlan.*;

/** Read-only metadata mapping contracts. No SDK, value payload, endpoint or credential mutation. */
final class CredentialMetadataAdapter implements Providers {
    record DescribeRequest(String secretId) { @Override public String toString() { return "DescribeRequest[redacted]"; } }
    record ListRequest(String secretId, boolean includeDeprecated, int maxResults, String nextToken) {
        @Override public String toString() { return "ListRequest[redacted]"; }
    }
    record Description(String arn, Instant deletionDate, Map<String, List<String>> versionsToStages, Instant observedAt) {
        Description {
            if (versionsToStages == null || versionsToStages.size() > 100) throw unavailable();
            versionsToStages = versionsToStages.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> {
                if (entry.getValue() == null || entry.getValue().size() > 20) throw unavailable(); return List.copyOf(entry.getValue());
            }));
        }
        @Override public String toString() { return "Description[redacted]"; }
    }
    record VersionPage(String arn, List<String> versionIds, String nextToken, Instant observedAt) {
        VersionPage { if (versionIds == null || versionIds.size() > 100) throw unavailable(); versionIds = List.copyOf(versionIds); }
        @Override public String toString() { return "VersionPage[redacted]"; }
    }
    interface Transport {
        Description describe(DescribeRequest request, CallContext context) throws Exception;
        VersionPage listVersions(ListRequest request, CallContext context) throws Exception;
    }
    interface ProofProvider { Probe probe(Intent intent, CallContext context) throws Exception; }
    private final Intent approved;
    private final Transport transport;
    private final ProofProvider proof;
    private final Clock clock;
    CredentialMetadataAdapter(Intent approved, Transport transport, ProofProvider proof, Clock clock) {
        this.approved = approved; this.transport = transport; this.proof = proof; this.clock = clock;
    }

    public Labels labels(Binding binding, CallContext context) throws Exception {
        try {
            context.check(); if (!approved.binding().equals(binding)) throw unavailable();
            Instant started = clock.instant();
            var response = transport.describe(new DescribeRequest(binding.secretArn()), context); context.check();
            if (!binding.secretArn().equals(response.arn()) || response.deletionDate() != null) throw unavailable();
            UUID current = null, pending = null;
            for (var entry : response.versionsToStages().entrySet()) {
                validateId(entry.getKey()); var stages = entry.getValue();
                if (stages.size() > 20 || new HashSet<>(stages).size() != stages.size()) throw unavailable();
                for (var stage : stages) {
                    if (stage.isBlank() || stage.length() > 256 || stage.chars().anyMatch(Character::isISOControl)) throw unavailable();
                    if (stage.equals("AWSCURRENT")) { if (current != null) throw unavailable(); current = parseStageId(entry.getKey()); }
                    if (stage.equals("AWSPENDING")) { if (pending != null) throw unavailable(); pending = parseStageId(entry.getKey()); }
                }
            }
            if (current == null) throw unavailable();
            return new Labels(binding, current, pending, oldest(started, response.observedAt()));
        } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new InterruptedException("Metadata provider interrupted"); }
        catch (Exception failure) { throw unavailable(); }
    }
    public Version version(VersionRead request, CallContext context) throws Exception {
        try {
            context.check(); if (!approved.pendingRead().equals(request)) throw unavailable();
            Instant started = clock.instant();
            Instant observed = started;
            var versions = new HashSet<String>(); var tokens = new HashSet<String>(); String token = null;
            for (int page = 0; page < 3; page++) {
                context.check();
                var response = transport.listVersions(new ListRequest(request.secretId(), true, 100, token), context); context.check();
                if (!request.secretId().equals(response.arn())) throw unavailable();
                Instant measured = oldest(started, response.observedAt()); if (measured.isBefore(observed)) observed = measured;
                for (var id : response.versionIds()) { validateId(id); if (!versions.add(id) || versions.size() > 200) throw unavailable(); }
                token = response.nextToken();
                if (token == null) {
                    if (!versions.contains(request.versionId().toString())) throw unavailable();
                    return new Version(approved.binding(), request, observed);
                }
                if (token.isEmpty() || token.length() > 4096 || token.chars().anyMatch(Character::isISOControl) || !tokens.add(token)) throw unavailable();
            }
            throw unavailable(); // complete results required, even if the pin appeared on an earlier page
        } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new InterruptedException("Metadata provider interrupted"); }
        catch (Exception failure) { throw unavailable(); }
    }
    public Probe probe(Intent intent, CallContext context) throws Exception {
        try {
            context.check(); if (!approved.equals(intent)) throw unavailable();
            var result = proof.probe(intent, context); context.check(); return result;
        } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new InterruptedException("Metadata provider interrupted"); }
        catch (Exception failure) { throw unavailable(); }
    }
    private Instant oldest(Instant started, Instant observed) {
        Instant now = clock.instant();
        if (observed == null || observed.isAfter(now) || Duration.between(observed, now).compareTo(Duration.ofSeconds(30)) > 0) throw unavailable();
        return started.isBefore(observed) ? started : observed;
    }
    private static void validateId(String id) {
        if (id == null || id.length() < 32 || id.length() > 64 || id.chars().anyMatch(Character::isISOControl)) throw unavailable();
    }
    private static UUID parseStageId(String id) {
        UUID value = UUID.fromString(id); if (!value.toString().equals(id)) throw unavailable(); return value;
    }
    private static IllegalStateException unavailable() { return new IllegalStateException("Credential metadata unavailable"); }
    @Override public String toString() { return "CredentialMetadataAdapter[redacted]"; }
}
