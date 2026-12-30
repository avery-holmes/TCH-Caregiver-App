-- Disposable metadata-only review quarantine. No retry, settlement or external action.
DO $guard$
BEGIN
    IF current_setting('tch.bootstrap_scope', true) IS DISTINCT FROM 'DISPOSABLE_TEST'
       OR current_database() !~ '^tch_role_probe_[a-f0-9]{32}$'
       OR to_regclass('tch_recovery_probe.activation_receipt') IS NULL
       OR to_regclass('tch_recovery_probe.activation_review') IS NOT NULL THEN
        RAISE EXCEPTION 'Recovery review requires a fresh marked attempt fixture';
    END IF;
END
$guard$;

CREATE TABLE tch_recovery_probe.activation_review (
    attempt_id UUID PRIMARY KEY REFERENCES tch_recovery_probe.activation_attempt(attempt_id),
    reviewer_worker UUID NOT NULL,
    reviewer_generation BIGINT NOT NULL CHECK (reviewer_generation > 0),
    source_revision BIGINT NOT NULL CHECK (source_revision >= 0),
    receipt_state TEXT NOT NULL DEFAULT 'MISSING' CHECK (receipt_state IN ('MISSING', 'UNKNOWN', 'NOT_SENT', 'ACKNOWLEDGED')),
    reviewed_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
REVOKE ALL ON tch_recovery_probe.activation_review FROM PUBLIC;

CREATE FUNCTION tch_recovery_probe.guard_recovery_review() RETURNS trigger LANGUAGE plpgsql AS $body$
DECLARE
    attempt tch_recovery_probe.activation_attempt%ROWTYPE;
    claim tch_recovery_probe.coordinator_claim%ROWTYPE;
    operation tch_recovery_probe.activation_operation%ROWTYPE;
BEGIN
    IF TG_OP <> 'INSERT' THEN RAISE EXCEPTION 'Recovery review is append-only'; END IF;
    SELECT * INTO STRICT attempt FROM tch_recovery_probe.activation_attempt WHERE attempt_id = NEW.attempt_id;
    SELECT * INTO claim FROM tch_recovery_probe.coordinator_claim WHERE operation_id = attempt.operation_id FOR UPDATE;
    IF NOT FOUND OR claim.worker_id IS DISTINCT FROM NEW.reviewer_worker OR claim.generation <> NEW.reviewer_generation
       OR claim.lease_until IS NULL OR claim.lease_until <= clock_timestamp()
       OR NEW.reviewer_worker::text IS DISTINCT FROM current_setting('tch.coordinator_worker', true)
       OR NEW.reviewer_generation::text IS DISTINCT FROM current_setting('tch.coordinator_generation', true) THEN
        RAISE EXCEPTION 'Current review ownership is required';
    END IF;
    SELECT * INTO STRICT operation FROM tch_recovery_probe.activation_operation WHERE operation_id = attempt.operation_id FOR UPDATE;
    IF operation.phase <> attempt.phase OR operation.revision <> NEW.source_revision THEN
        RAISE EXCEPTION 'Recovery review checkpoint changed';
    END IF;
    -- Derive the diagnostic state from durable rows, never the caller's submitted label.
    SELECT COALESCE((SELECT completion FROM tch_recovery_probe.activation_receipt WHERE attempt_id = NEW.attempt_id), 'MISSING') INTO NEW.receipt_state;
    NEW.reviewed_at := clock_timestamp();
    UPDATE tch_recovery_probe.activation_operation SET phase = 'REVIEW_REQUIRED', revision = revision + 1
        WHERE operation_id = attempt.operation_id AND revision = NEW.source_revision;
    RETURN NEW;
END
$body$;
REVOKE ALL ON FUNCTION tch_recovery_probe.guard_recovery_review() FROM PUBLIC;
CREATE TRIGGER recovery_review_guard BEFORE INSERT OR UPDATE OR DELETE ON tch_recovery_probe.activation_review
    FOR EACH ROW EXECUTE FUNCTION tch_recovery_probe.guard_recovery_review();
