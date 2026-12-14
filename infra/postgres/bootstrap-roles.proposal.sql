-- Executable reference for DISPOSABLE TESTS ONLY. Not an application migration.
-- Intentionally fails on reused/nonempty targets or existing roles; never reconciles
-- an existing cluster's roles, ownership or credentials. Caller must use one transaction.
DO $bootstrap$
BEGIN
    IF current_setting('tch.bootstrap_scope', true) IS DISTINCT FROM 'DISPOSABLE_TEST'
       OR current_database() !~ '^tch_role_probe_[a-f0-9]{32}$' THEN
        RAISE EXCEPTION 'Role preparation requires an explicitly marked disposable probe database';
    END IF;
    IF EXISTS (SELECT FROM pg_roles WHERE rolname IN
        ('tch_schema_owner', 'tch_migrator', 'tch_runtime', 'tch_session_runtime'))
       OR EXISTS (SELECT FROM pg_class WHERE relnamespace = 'public'::regnamespace)
       OR EXISTS (SELECT FROM pg_namespace WHERE nspname = 'tch_sessions') THEN
        RAISE EXCEPTION 'Role preparation requires fresh roles and empty application schemas';
    END IF;
END
$bootstrap$;

CREATE ROLE tch_schema_owner NOLOGIN NOINHERIT NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
CREATE ROLE tch_migrator NOLOGIN NOINHERIT NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
CREATE ROLE tch_runtime NOLOGIN NOINHERIT NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
CREATE ROLE tch_session_runtime NOLOGIN NOINHERIT NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;

-- Migration connection must explicitly SET ROLE before running Flyway. Objects and
-- default ACLs then belong to one stable NOLOGIN owner, independent of secret rotation.
GRANT tch_schema_owner TO tch_migrator WITH INHERIT FALSE;
GRANT tch_schema_owner TO tch_migrator WITH SET TRUE;
-- PostgreSQL 17's CREATEROLE does not imply SET ROLE. Bootstrap is a privileged
-- separate identity, not the migrator/runtime; grant explicit owner access.
GRANT tch_schema_owner TO CURRENT_USER WITH INHERIT FALSE;
GRANT tch_schema_owner TO CURRENT_USER WITH SET TRUE;

DO $database_acl$
BEGIN
    EXECUTE format('REVOKE ALL ON DATABASE %I FROM PUBLIC', current_database());
    EXECUTE format('GRANT CONNECT ON DATABASE %I TO tch_migrator, tch_runtime, tch_session_runtime', current_database());
    EXECUTE format('GRANT CONNECT, CREATE ON DATABASE %I TO tch_schema_owner', current_database());
END
$database_acl$;

REVOKE ALL ON SCHEMA public FROM PUBLIC;
ALTER SCHEMA public OWNER TO tch_schema_owner;
SET LOCAL ROLE tch_schema_owner;
CREATE SCHEMA tch_sessions AUTHORIZATION tch_schema_owner;
GRANT USAGE ON SCHEMA public TO tch_runtime;
GRANT USAGE ON SCHEMA tch_sessions TO tch_session_runtime;

-- No default table/sequence grants: each reviewed migration needs an explicit ACL.
-- Revoke globally: schema-local revokes cannot undo global PUBLIC function EXECUTE.
ALTER DEFAULT PRIVILEGES FOR ROLE tch_schema_owner REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;
