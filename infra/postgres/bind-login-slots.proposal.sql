-- DISPOSABLE TEST reference only, not a migration or password/secret loader.
-- Caller owns one transaction. Fresh slots remain NOLOGIN until a separately
-- reviewed credential activation step; never alters existing roles.
DO $slots$
DECLARE
    slot record;
BEGIN
    IF current_setting('tch.bootstrap_scope', true) IS DISTINCT FROM 'DISPOSABLE_TEST'
       OR current_database() !~ '^tch_role_probe_[a-f0-9]{32}$' THEN
        RAISE EXCEPTION 'Login bindings require the marked disposable probe database';
    END IF;
    IF EXISTS (SELECT FROM pg_roles WHERE rolname IN
        ('tch_app_login_a', 'tch_app_login_b', 'tch_session_login_a',
         'tch_session_login_b', 'tch_migration_login_a', 'tch_migration_login_b'))
       OR (SELECT count(*) FROM pg_roles WHERE rolname IN
           ('tch_runtime', 'tch_session_runtime', 'tch_migrator')
           AND NOT (rolcanlogin OR rolsuper OR rolcreatedb OR rolcreaterole OR rolreplication OR rolbypassrls)) <> 3 THEN
        RAISE EXCEPTION 'Login bindings require fresh slots and restricted permission groups';
    END IF;
    FOR slot IN SELECT * FROM (VALUES
        ('tch_app_login_a', 'tch_runtime', false),
        ('tch_app_login_b', 'tch_runtime', false),
        ('tch_session_login_a', 'tch_session_runtime', false),
        ('tch_session_login_b', 'tch_session_runtime', false),
        ('tch_migration_login_a', 'tch_migrator', true),
        ('tch_migration_login_b', 'tch_migrator', true)
    ) AS bindings(login_name, group_name, can_set_role)
    LOOP
        EXECUTE format('CREATE ROLE %I NOLOGIN NOINHERIT NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS', slot.login_name);
        EXECUTE format('GRANT %I TO %I WITH INHERIT TRUE', slot.group_name, slot.login_name);
        EXECUTE format('GRANT %I TO %I WITH SET %s', slot.group_name, slot.login_name, CASE WHEN slot.can_set_role THEN 'TRUE' ELSE 'FALSE' END);
        EXECUTE format('GRANT %I TO %I WITH ADMIN FALSE', slot.group_name, slot.login_name);
    END LOOP;
END
$slots$;
