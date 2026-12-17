-- Catalog sync from Challazo: a university or batch that Challazo removes but students still
-- use is marked inactive instead of deleted, the same as products.
ALTER TABLE universities ADD COLUMN is_active BOOLEAN NOT NULL DEFAULT true;
ALTER TABLE batches ADD COLUMN is_active BOOLEAN NOT NULL DEFAULT true;

-- Challazo treats a missing batch headcount as unset, so synced batches may have none.
-- The existing check (total_students >= 1) still applies when it is set.
ALTER TABLE batches ALTER COLUMN total_students DROP NOT NULL;
