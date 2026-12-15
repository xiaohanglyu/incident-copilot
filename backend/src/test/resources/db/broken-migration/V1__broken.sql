-- Deliberately invalid SQL. DatabaseMigrationIT points Flyway at this location to prove
-- that a migration failure stops startup instead of leaving a half-migrated database.
CREATE TABLE incidents (id uuid PRIMARY KEY, NOT A COLUMN DEFINITION);
