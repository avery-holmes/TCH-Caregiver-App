"""Verify preparation-only dependencies/resources are absent from the packaged runtime."""

from pathlib import Path
import zipfile


archive = Path("server/target/tch-beta-service-0.1.0-SNAPSHOT.jar")
with zipfile.ZipFile(archive) as package:
    leaked = [name for name in package.namelist() if (
        name.startswith("BOOT-INF/lib/spring-session-")
        or name.startswith("BOOT-INF/classes/operations/")
        or "JdbcSharedSessionPreparationTest" in name
        or "SharedSessionHttpPreparationTest" in name
        or "SessionAttributeCodecPreparationTest" in name
        or name.startswith("BOOT-INF/classes/care/tch/sessionprobe/")
    )]
if leaked:
    raise SystemExit("Preparation content leaked into the runtime archive: " + ", ".join(leaked))
print("Runtime archive excludes Spring Session preparation dependencies, tests and bootstrap references.")
