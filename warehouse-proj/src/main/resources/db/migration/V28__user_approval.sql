-- A user can only sign in once an administrator has approved the account (Users page).
-- New accounts start unapproved; everyone who exists today keeps their access.
ALTER TABLE app_users ADD COLUMN is_approved BOOLEAN NOT NULL DEFAULT FALSE;

UPDATE app_users SET is_approved = TRUE;
