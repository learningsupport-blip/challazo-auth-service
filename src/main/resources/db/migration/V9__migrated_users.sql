-- Users imported from Challazo's Firebase (POST /internal/users/import).

-- A migrated user may still have only their Firebase password hash (replaced by BCrypt at
-- their first login), or no password at all (for example a phone-only Firebase account).
ALTER TABLE users ALTER COLUMN password_hash DROP NOT NULL;

-- Firebase's modified scrypt hash and the user's salt, both base64, as Firebase exports them.
ALTER TABLE users ADD COLUMN firebase_password_hash VARCHAR(255);
ALTER TABLE users ADD COLUMN firebase_salt VARCHAR(255);
ALTER TABLE users ADD CONSTRAINT ck_users_firebase_hash_salt
    CHECK ((firebase_password_hash IS NULL) = (firebase_salt IS NULL));

-- The Firebase user ID, which challazo-backend keeps using as the Firestore document ID.
ALTER TABLE users ADD COLUMN legacy_uid VARCHAR(128);
CREATE UNIQUE INDEX ux_users_legacy_uid ON users (legacy_uid);

-- True for users the import created. An existing user it only matched by email (such as the
-- Super Admin) stays false, so a later import never overwrites their role or profile.
ALTER TABLE users ADD COLUMN imported_from_firebase BOOLEAN NOT NULL DEFAULT false;
