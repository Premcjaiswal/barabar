-- A counter that every access token of an account carries a copy of. Raising it ends all of
-- the account's sessions at once, including access tokens that have not expired yet.
-- See docs/DATABASE_SCHEMA.md section 3.1 and docs/ARCHITECTURE.md section 6.1.

ALTER TABLE users
    ADD COLUMN session_epoch INT NOT NULL DEFAULT 0 AFTER status;
