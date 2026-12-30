-- DISPOSABLE reference only, run as schema owner after bounded V1/V2 migrations.
-- No ALL TABLES / future-feeding / Flyway / session grants. No credentials or LOGIN.
DO $guard$
BEGIN
    IF current_setting('tch.bootstrap_scope', true) IS DISTINCT FROM 'DISPOSABLE_TEST'
       OR current_database() !~ '^tch_role_probe_[a-f0-9]{32}$'
       OR current_user <> 'tch_schema_owner' THEN
        RAISE EXCEPTION 'Runtime grants require the disposable probe and explicit schema owner';
    END IF;
END
$guard$;

GRANT SELECT, INSERT ON public.caregiver_account TO tch_runtime;
GRANT SELECT, INSERT, UPDATE ON public.child_profile TO tch_runtime;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.care_circle_membership TO tch_runtime;
GRANT SELECT, INSERT, UPDATE ON public.care_circle_invitation TO tch_runtime;
