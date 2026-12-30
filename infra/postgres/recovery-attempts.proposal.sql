-- Disposable-only durable correlation rehearsal. Never Flyway or runtime bootstrap.
DO $guard$
BEGIN
    IF current_setting('tch.bootstrap_scope', true) IS DISTINCT FROM 'DISPOSABLE_TEST'
       OR current_database() !~ '^tch_role_probe_[a-f0-9]{32}$'
       OR to_regclass('tch_recovery_probe.coordinator_claim') IS NULL
       OR to_regclass('tch_recovery_probe.activation_attempt') IS NOT NULL THEN
        RAISE EXCEPTION 'Attempts require a fresh marked ownership fixture';
    END IF;
END
$guard$;

CREATE TABLE tch_recovery_probe.activation_attempt (
    attempt_id UUID PRIMARY KEY,
    operation_id UUID NOT NULL REFERENCES tch_recovery_probe.activation_operation(operation_id),
    worker_id UUID NOT NULL,
    generation BIGINT NOT NULL CHECK (generation > 0),
    operation_revision BIGINT NOT NULL CHECK (operation_revision >= 0),
    phase TEXT NOT NULL CHECK (phase IN ('APPLYING', 'PROMOTING')),
    prepared_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    -- No retry/settlement mechanism exists yet: even a revision bump cannot allocate another attempt.
    UNIQUE (operation_id, phase)
);
CREATE TABLE tch_recovery_probe.activation_receipt (
    attempt_id UUID PRIMARY KEY REFERENCES tch_recovery_probe.activation_attempt(attempt_id),
    completion TEXT NOT NULL CHECK (completion IN ('ACKNOWLEDGED', 'NOT_SENT', 'UNKNOWN')),
    received_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
REVOKE ALL ON tch_recovery_probe.activation_attempt, tch_recovery_probe.activation_receipt FROM PUBLIC;

CREATE FUNCTION tch_recovery_probe.guard_attempt_metadata() RETURNS trigger LANGUAGE plpgsql AS $body$
DECLARE
    operation UUID;
    worker UUID;
    ownership BIGINT;
    expected_phase TEXT;
    expected_revision BIGINT;
    claim tch_recovery_probe.coordinator_claim%ROWTYPE;
    checkpoint tch_recovery_probe.activation_operation%ROWTYPE;
    attempt tch_recovery_probe.activation_attempt%ROWTYPE;
BEGIN
    IF TG_OP <> 'INSERT' THEN RAISE EXCEPTION 'Attempt and receipt metadata is append-only'; END IF;
    IF TG_TABLE_NAME = 'activation_attempt' THEN
        operation := NEW.operation_id; worker := NEW.worker_id; ownership := NEW.generation;
        expected_phase := NEW.phase; expected_revision := NEW.operation_revision;
    ELSE
        SELECT * INTO STRICT attempt FROM tch_recovery_probe.activation_attempt WHERE attempt_id = NEW.attempt_id;
        operation := attempt.operation_id; worker := attempt.worker_id; ownership := attempt.generation;
        expected_phase := attempt.phase; expected_revision := attempt.operation_revision;
    END IF;
    -- Same lock order as the coordinator: claim first, then operation.
    SELECT * INTO claim FROM tch_recovery_probe.coordinator_claim WHERE operation_id = operation FOR UPDATE;
    IF NOT FOUND OR claim.worker_id IS DISTINCT FROM worker OR claim.generation <> ownership
       OR claim.lease_until IS NULL OR claim.lease_until <= clock_timestamp()
       OR worker::text IS DISTINCT FROM current_setting('tch.coordinator_worker', true)
       OR ownership::text IS DISTINCT FROM current_setting('tch.coordinator_generation', true) THEN
        RAISE EXCEPTION 'Current attempt ownership is required';
    END IF;
    SELECT * INTO STRICT checkpoint FROM tch_recovery_probe.activation_operation WHERE operation_id = operation FOR UPDATE;
    IF checkpoint.phase <> expected_phase OR checkpoint.revision <> expected_revision THEN
        RAISE EXCEPTION 'Attempt checkpoint changed';
    END IF;
    IF TG_TABLE_NAME = 'activation_attempt' THEN
        IF NEW.phase = 'PROMOTING' AND EXISTS (
            SELECT FROM tch_recovery_probe.activation_attempt previous
            LEFT JOIN tch_recovery_probe.activation_receipt receipt USING (attempt_id)
            WHERE previous.operation_id = operation AND previous.phase = 'APPLYING'
              AND receipt.completion IS DISTINCT FROM 'ACKNOWLEDGED'
        ) THEN RAISE EXCEPTION 'An unresolved apply attempt blocks promotion'; END IF;
        NEW.prepared_at := clock_timestamp();
    ELSE
        NEW.received_at := clock_timestamp();
        IF NEW.received_at < attempt.prepared_at THEN RAISE EXCEPTION 'Receipt clock moved before attempt'; END IF;
    END IF;
    RETURN NEW;
END
$body$;
REVOKE ALL ON FUNCTION tch_recovery_probe.guard_attempt_metadata() FROM PUBLIC;
CREATE TRIGGER attempt_metadata_guard BEFORE INSERT OR UPDATE OR DELETE ON tch_recovery_probe.activation_attempt
    FOR EACH ROW EXECUTE FUNCTION tch_recovery_probe.guard_attempt_metadata();
CREATE TRIGGER receipt_metadata_guard BEFORE INSERT OR UPDATE OR DELETE ON tch_recovery_probe.activation_receipt
    FOR EACH ROW EXECUTE FUNCTION tch_recovery_probe.guard_attempt_metadata();
