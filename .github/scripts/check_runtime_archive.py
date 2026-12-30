"""Verify dormant runtime wiring is packaged and test/bootstrap scaffolding stays out."""

from pathlib import Path
import zipfile


archive = Path("server/target/tch-beta-service-0.1.0-SNAPSHOT.jar")
with zipfile.ZipFile(archive) as package:
    names = package.namelist()
    required = {
        "BOOT-INF/classes/care/tch/beta/session/SessionAttributeCodec.class",
        "BOOT-INF/classes/care/tch/beta/session/SharedSessionConfiguration.class",
        "BOOT-INF/classes/care/tch/beta/session/RuntimeSessionPolicy.class",
        "BOOT-INF/classes/care/tch/beta/operations/ReadinessController.class",
    }
    if not required.issubset(names) or not any(name.startswith("BOOT-INF/lib/spring-session-jdbc-") for name in names):
        raise SystemExit("Runtime archive is missing explicit shared-session wiring.")
    settings = package.read("BOOT-INF/classes/application.properties").decode("utf-8")
    if "tch.sessions.enabled=false" not in settings.splitlines() or "tch.sessions.schema-reviewed=false" not in settings.splitlines():
        raise SystemExit("Shared sessions must remain disabled and schema review off by default.")
    if "tch.readiness.enabled=false" not in settings.splitlines():
        raise SystemExit("Readiness must remain disabled by default.")
    if "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.session.SessionAutoConfiguration" not in settings.splitlines():
        raise SystemExit("Automatic session-store switching must remain disabled.")
    leaked = [name for name in package.namelist() if (
        name.startswith("BOOT-INF/classes/operations/")
        or "DisposableCredentialActivation" in name
        or "CredentialActivationPreparationTest" in name
        or "CredentialRecoveryPlan" in name
        or "CredentialRecoveryJournalPreparationTest" in name
        or "DisposableActivationJournal" in name
        or "DisposableActivationCoordinator" in name
        or "DisposableCredentialProbe" in name
        or "CredentialEvidenceCollector" in name
        or "CoordinatorOwnershipPreparationTest" in name
        or "BoundedCredentialProviders" in name
        or "CredentialMetadataAdapter" in name
        or "ProviderBoundaryPreparationTest" in name
        or "CredentialPaginationTest" in name
        or "LoopbackMetadataTransport" in name
        or "AwsReadOnlyMetadataAdapter" in name
        or "OfflineSecretsManagerFixture" in name
        or "RecoveryReconciliationContract" in name
        or "NativeSdkMetadataFixture" in name
        or "DisposableRecoveryAttempts" in name
        or "DurableRecoveryAttemptPreparationTest" in name
        or "DisposableRecoveryReview" in name
        or "UncertainRecoveryReviewPreparationTest" in name
        or name.startswith("BOOT-INF/lib/secretsmanager-")
        or name.startswith("BOOT-INF/lib/sdk-core-")
        or name.startswith("BOOT-INF/lib/apache5-client-")
        or "JdbcSharedSessionPreparationTest" in name
        or "SharedSessionHttpPreparationTest" in name
        or "SharedSessionSecurityPreparationTest" in name
        or "SessionAttributeCodecPreparationTest" in name
        or "SharedSessionHttpsPreparationTest" in name
        or "SharedSessionHttpFixture" in name
        or "RuntimeReadinessPreparationTest" in name
        or "DatabaseTlsPreparationTest" in name
        or name.startswith("BOOT-INF/classes/care/tch/sessionprobe/")
    )]
if leaked:
    raise SystemExit("Preparation content leaked into the runtime archive: " + ", ".join(leaked))
print("Runtime archive contains disabled-by-default session wiring and excludes test/bootstrap scaffolding.")
