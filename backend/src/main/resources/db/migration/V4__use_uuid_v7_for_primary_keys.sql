-- New users and projects get UUID v7 keys from PostgreSQL 18's built-in uuidv7(). The
-- keys start with a timestamp, so new rows land at the end of the primary key index
-- instead of at random places in it.
--
-- Only the default changes: existing UUID v4 keys, and every reference to them, stay as
-- they are. Order by created_at, never by id, when time matters.
--
-- Fails on PostgreSQL 17 and older, where uuidv7() does not exist, and Flyway then
-- stops startup.

ALTER TABLE users ALTER COLUMN id SET DEFAULT uuidv7();

ALTER TABLE projects ALTER COLUMN id SET DEFAULT uuidv7();
