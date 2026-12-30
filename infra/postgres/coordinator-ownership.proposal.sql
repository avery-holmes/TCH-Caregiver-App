-- Optional disposable-only extension to the recovery journal; not an app migration.
DO $guard$
BEGIN
    IF current_setting('tch.bootstrap_scope', true) IS DISTINCT FROM 'DISPOSABLE_TEST'
       OR current_database() !~ '^tch_role_probe_[a-f0-9]{32}$'
       OR to_regclass('tch_recovery_probe.activation_operation') IS NULL
       OR to_regclass('tch_recovery_probe.coordinator_claim') IS NOT NULL THEN
        RAISE EXCEPTION 'Coordinator ownership requires a fresh marked recovery fixture';
    END IF;
END
$guard$;

CREATE TABLE tch_recovery_probe.coordinator_claim (
    operation_id UUID PRIMARY KEY REFERENCES tch_recovery_probe.activation_operation(operation_id),
    worker_id UUID,
    generation BIGINT NOT NULL CHECK (generation > 0),
    lease_until TIMESTAMPTZ,
    CHECK ((worker_id IS NULL) = (lease_until IS NULL))
);
REVOKE ALL ON tch_recovery_probe.coordinator_claim FROM PUBLIC;

CREATE FUNCTION tch_recovery_probe.require_coordinator() RETURNS trigger LANGUAGE plpgsql AS $body$
DECLARE claim tch_recovery_probe.coordinator_claim%ROWTYPE;
BEGIN
    SELECT * INTO claim FROM tch_recovery_probe.coordinator_claim
        WHERE operation_id = OLD.operation_id FOR UPDATE;
    IF NOT FOUND OR claim.worker_id IS NULL OR claim.lease_until <= clock_timestamp()
       OR claim.worker_id::text IS DISTINCT FROM current_setting('tch.coordinator_worker', true)
       OR claim.generation::text IS DISTINCT FROM current_setting('tch.coordinator_generation', true) THEN
        RAISE EXCEPTION 'A current coordinator claim is required';
    END IF;
    RETURN NEW;
END
$body$;
REVOKE ALL ON FUNCTION tch_recovery_probe.require_coordinator() FROM PUBLIC;
CREATE TRIGGER coordinator_requires_claim BEFORE UPDATE ON tch_recovery_probe.activation_operation
    FOR EACH ROW EXECUTE FUNCTION tch_recovery_probe.require_coordinator();
