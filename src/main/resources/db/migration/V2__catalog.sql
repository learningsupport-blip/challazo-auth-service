-- Phase 2: catalog. Products, NIAT campuses (universities) and their batches.

-- A product is the NxtWave programme a student belongs to. Students pick one at
-- sign-up; non-NxtWave students go on the single GENERAL product.
CREATE TABLE products (
    id                           UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    name                         VARCHAR(100) NOT NULL,
    category                     VARCHAR(20)  NOT NULL,
    associate_all_niat_campuses  BOOLEAN      NOT NULL DEFAULT false,
    -- Stored only. A later phase checks the student's mobile against the NxtWave portal.
    profile_verification_enabled BOOLEAN      NOT NULL DEFAULT false,
    is_active                    BOOLEAN      NOT NULL DEFAULT true,
    created_at                   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at                   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_products_category CHECK (category IN ('NIAT', 'NON_NIAT', 'GENERAL')),
    CONSTRAINT ck_products_associate_all_niat_only
        CHECK (NOT associate_all_niat_campuses OR category = 'NIAT')
);

-- Names are unique ignoring case ("NIAT" and "niat" are the same product).
CREATE UNIQUE INDEX ux_products_name ON products (lower(name));
-- Only one GENERAL product.
CREATE UNIQUE INDEX ux_products_single_general ON products (category) WHERE category = 'GENERAL';

CREATE TRIGGER trg_products_updated_at BEFORE UPDATE ON products
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();


-- NIAT campuses. college_type 'NIAT' asks students for a NIAT ID, 'Non NIAT' for a College ID.
CREATE TABLE universities (
    id             UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    name           VARCHAR(200) NOT NULL,
    location       VARCHAR(200) NOT NULL,
    college_type   VARCHAR(20)  NOT NULL DEFAULT 'NIAT',
    total_students INTEGER,
    -- User who created it. TODO(phase 3): add FK to users(id) once the users table exists.
    created_by     UUID,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_universities_college_type CHECK (college_type IN ('NIAT', 'Non NIAT')),
    CONSTRAINT ck_universities_total_students CHECK (total_students IS NULL OR total_students >= 1),
    CONSTRAINT ck_universities_total_students_niat_only
        CHECK (total_students IS NULL OR college_type = 'NIAT')
);

-- Name + location is unique ignoring case.
CREATE UNIQUE INDEX ux_universities_name_location ON universities (lower(name), lower(location));

CREATE TRIGGER trg_universities_updated_at BEFORE UPDATE ON universities
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();


-- A batch (for example "2024-2028") belongs to exactly one university.
-- Deleting a university deletes its batches.
CREATE TABLE batches (
    id             UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    university_id  UUID         NOT NULL REFERENCES universities (id) ON DELETE CASCADE,
    name           VARCHAR(100) NOT NULL,
    total_students INTEGER      NOT NULL,
    -- TODO(phase 3): add FK to users(id) once the users table exists.
    created_by     UUID,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_batches_total_students CHECK (total_students >= 1)
);

-- Batch names are unique within a university, ignoring case.
CREATE UNIQUE INDEX ux_batches_university_name ON batches (university_id, lower(name));

CREATE TRIGGER trg_batches_updated_at BEFORE UPDATE ON batches
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
