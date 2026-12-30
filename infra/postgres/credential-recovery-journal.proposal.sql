-- Disposable protocol rehearsal only; not Flyway, an application schema or a hosted journal.
DO $guard$
BEGIN
    IF current_setting('tch.bootstrap_scope', true) IS DISTINCT FROM 'DISPOSABLE_TEST'
       OR current_database() !~ '^tch_role_probe_[a-f0-9]{32}$'
       OR EXISTS (SELECT FROM pg_namespace WHERE nspname = 'tch_recovery_probe') THEN
        RAISE EXCEPTION 'Recovery journal requires a fresh marked disposable target';
    END IF;
END
$guard$;

CREATE SCHEMA tch_recovery_probe;
REVOKE ALL ON SCHEMA tch_recovery_probe FROM PUBLIC;
CREATE TABLE tch_recovery_probe.activation_operation (
    operation_id UUID PRIMARY KEY,
    target_id UUID NOT NULL,
    database_name TEXT NOT NULL CHECK (database_name ~ '^tch_role_probe_[a-f0-9]{32}$'),
    slot TEXT NOT NULL CHECK (slot IN ('tch_app_login_a', 'tch_app_login_b', 'tch_session_login_a', 'tch_session_login_b')),
    secret_arn TEXT NOT NULL CHECK (secret_arn ~ '^arn:aws:secretsmanager:us-east-1:000000000000:secret:tch-probe-[a-f0-9]{32}-ABCDEF$'),
    expected_current UUID NOT NULL,
    pending_version UUID NOT NULL CHECK (pending_version <> expected_current),
    phase TEXT NOT NULL CHECK (phase IN ('PLANNED', 'APPLYING', 'VERIFIED', 'PROMOTING', 'PROMOTED', 'REVIEW_REQUIRED')),
    revision BIGINT NOT NULL DEFAULT 0 CHECK (revision >= 0),
    UNIQUE (secret_arn, pending_version)
);
-- Unresolved operations continue blocking a second intent; review is not permission to reuse a slot.
CREATE UNIQUE INDEX recovery_active_secret ON tch_recovery_probe.activation_operation (secret_arn) WHERE phase <> 'PROMOTED';
CREATE UNIQUE INDEX recovery_active_slot ON tch_recovery_probe.activation_operation (database_name, slot) WHERE phase <> 'PROMOTED';

CREATE FUNCTION tch_recovery_probe.guard_operation() RETURNS trigger LANGUAGE plpgsql AS $body$
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.phase <> 'PLANNED' OR NEW.revision <> 0 THEN
            RAISE EXCEPTION 'Recovery operations must begin at the planned checkpoint';
        END IF;
        RETURN NEW;
    END IF;
    IF ROW(NEW.operation_id, NEW.target_id, NEW.database_name, NEW.slot, NEW.secret_arn, NEW.expected_current, NEW.pending_version)
       IS DISTINCT FROM ROW(OLD.operation_id, OLD.target_id, OLD.database_name, OLD.slot, OLD.secret_arn, OLD.expected_current, OLD.pending_version)
       OR NEW.revision <> OLD.revision + 1
       OR NOT (
           (OLD.phase = 'PLANNED' AND NEW.phase IN ('APPLYING', 'REVIEW_REQUIRED')) OR
           (OLD.phase = 'APPLYING' AND NEW.phase IN ('APPLYING', 'VERIFIED', 'REVIEW_REQUIRED')) OR
           (OLD.phase = 'VERIFIED' AND NEW.phase IN ('PROMOTING', 'REVIEW_REQUIRED')) OR
           (OLD.phase = 'PROMOTING' AND NEW.phase IN ('PROMOTING', 'PROMOTED', 'REVIEW_REQUIRED'))
       ) THEN
        RAISE EXCEPTION 'Recovery intent is immutable and phases require ordered compare-and-set updates';
    END IF;
    RETURN NEW;
END
$body$;
REVOKE ALL ON FUNCTION tch_recovery_probe.guard_operation() FROM PUBLIC;
CREATE TRIGGER recovery_ordered_update BEFORE INSERT OR UPDATE ON tch_recovery_probe.activation_operation
    FOR EACH ROW EXECUTE FUNCTION tch_recovery_probe.guard_operation();
REVOKE ALL ON tch_recovery_probe.activation_operation FROM PUBLIC;
