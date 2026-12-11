-- Phase 3: users and the staff roles they can hold.

-- Staff roles. The id is the role's key (a slug of its name), the same as
-- challazo-backend: the built-in "admin" role or a custom one such as "campus-team".
-- Renaming a custom role changes its id; ON UPDATE CASCADE moves its users along.
CREATE TABLE roles (
    id          VARCHAR(80)  PRIMARY KEY,
    name        VARCHAR(80)  NOT NULL,
    key         VARCHAR(80)  NOT NULL,
    built_in    BOOLEAN      NOT NULL DEFAULT false,
    assignable  BOOLEAN      NOT NULL DEFAULT true,
    summary     VARCHAR(200),
    created_by  UUID,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_roles_key_is_id CHECK (key = id)
);

CREATE TRIGGER trg_roles_updated_at BEFORE UPDATE ON roles
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- The application areas a role may open. The keys are a fixed list in code (Permissions).
CREATE TABLE role_permissions (
    role_id        VARCHAR(80) NOT NULL REFERENCES roles (id) ON UPDATE CASCADE ON DELETE CASCADE,
    permission_key VARCHAR(50) NOT NULL,
    PRIMARY KEY (role_id, permission_key)
);


-- A batch is referenced together with its university (see users below).
ALTER TABLE batches ADD CONSTRAINT ux_batches_id_university UNIQUE (id, university_id);


CREATE TABLE users (
    id                   UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    email                VARCHAR(320) NOT NULL,
    password_hash        VARCHAR(100) NOT NULL,
    first_name           VARCHAR(50)  NOT NULL,
    last_name            VARCHAR(50)  NOT NULL DEFAULT '',
    -- Same values as challazo-backend.
    role                 VARCHAR(20)  NOT NULL,
    -- Only for role 'custom'.
    custom_role_id       VARCHAR(80)  REFERENCES roles (id) ON UPDATE CASCADE ON DELETE RESTRICT,
    -- Evaluators: pending until an admin approves. Students: approved.
    approval_status      VARCHAR(20),
    is_active            BOOLEAN      NOT NULL DEFAULT true,
    email_verified_at    TIMESTAMPTZ,
    -- Phone OTP is not built yet, so this stays false.
    phone_verified       BOOLEAN      NOT NULL DEFAULT false,
    last_login_at        TIMESTAMPTZ,

    -- Student and staff profile.
    product_id           UUID         REFERENCES products (id) ON DELETE RESTRICT,
    is_nxtwave_student   BOOLEAN,
    university_id        UUID         REFERENCES universities (id) ON DELETE SET NULL,
    batch_id             UUID,
    -- Copied when the profile is saved, so the profile keeps them if the campus is deleted.
    university_name      VARCHAR(200),
    university_location  VARCHAR(200),
    batch_name           VARCHAR(100),
    college_type         VARCHAR(20),
    niat_id              VARCHAR(100),
    college_id           VARCHAR(50),
    mobile_no            VARCHAR(20),
    employee_id          VARCHAR(50),
    profile_completed    BOOLEAN      NOT NULL DEFAULT true,

    created_by           UUID         REFERENCES users (id) ON DELETE SET NULL,
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT ck_users_role CHECK (role IN ('super_admin', 'admin', 'custom', 'evaluator', 'student')),
    CONSTRAINT ck_users_custom_role CHECK ((role = 'custom') = (custom_role_id IS NOT NULL)),
    CONSTRAINT ck_users_approval_status CHECK (approval_status IS NULL OR approval_status IN ('pending', 'approved')),
    CONSTRAINT ck_users_college_type CHECK (college_type IS NULL OR college_type IN ('NIAT', 'Non NIAT')),
    -- A batch must belong to the user's university. Deleting a batch clears only batch_id
    -- (column list needs PostgreSQL 15+); the name snapshot above stays.
    CONSTRAINT fk_users_batch_university FOREIGN KEY (batch_id, university_id)
        REFERENCES batches (id, university_id) ON DELETE SET NULL (batch_id)
);

CREATE UNIQUE INDEX ux_users_email ON users (lower(email));
CREATE UNIQUE INDEX ux_users_niat_id ON users (niat_id);
CREATE UNIQUE INDEX ux_users_college_id ON users (college_id);
CREATE UNIQUE INDEX ux_users_mobile_no ON users (mobile_no);
CREATE UNIQUE INDEX ux_users_employee_id ON users (employee_id);
CREATE INDEX ix_users_role ON users (role);
CREATE INDEX ix_users_product_id ON users (product_id);
CREATE INDEX ix_users_university_id ON users (university_id);

CREATE TRIGGER trg_users_updated_at BEFORE UPDATE ON users
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();


-- Creator links on tables made before users existed.
ALTER TABLE roles ADD CONSTRAINT fk_roles_created_by
    FOREIGN KEY (created_by) REFERENCES users (id) ON DELETE SET NULL;
ALTER TABLE universities ADD CONSTRAINT fk_universities_created_by
    FOREIGN KEY (created_by) REFERENCES users (id) ON DELETE SET NULL;
ALTER TABLE batches ADD CONSTRAINT fk_batches_created_by
    FOREIGN KEY (created_by) REFERENCES users (id) ON DELETE SET NULL;


-- Built-in roles, as challazo-backend seeds them. Admin is assignable and has every
-- assignable permission; Student is listed but can't be given to staff.
INSERT INTO roles (id, name, key, built_in, assignable, summary) VALUES
    ('admin',   'Admin',   'admin',   true, true,  NULL),
    ('student', 'Student', 'student', true, false, 'Student portal');

INSERT INTO role_permissions (role_id, permission_key) VALUES
    ('admin', 'overview'),
    ('admin', 'submissions'),
    ('admin', 'hackathons'),
    ('admin', 'themes'),
    ('admin', 'requirements'),
    ('admin', 'video_analysis'),
    ('admin', 'analysis'),
    ('admin', 'student_management'),
    ('admin', 'evaluator_management'),
    ('admin', 'university_management'),
    ('admin', 'batch_management'),
    ('admin', 'product_management');
