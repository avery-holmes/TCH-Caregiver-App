-- Test-only unrelated future migration. Not in the application's migration location.
-- Proves the V1 -> V2 regression test stops even when a later migration is discovered.
CREATE TABLE future_migration_probe (id UUID PRIMARY KEY);
