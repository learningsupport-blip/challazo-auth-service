-- Baseline migration for challazo-auth-service.
--
-- Tables (users, products, universities, ...) are added by later phases,
-- each in its own V<n>__<description>.sql file. Never edit a migration
-- after it has been applied; add a new one instead.

-- Shared trigger function so every table can keep updated_at current:
--   CREATE TRIGGER trg_<table>_updated_at BEFORE UPDATE ON <table>
--   FOR EACH ROW EXECUTE FUNCTION set_updated_at();
CREATE OR REPLACE FUNCTION set_updated_at() RETURNS trigger AS $$
BEGIN
    NEW.updated_at = now();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
