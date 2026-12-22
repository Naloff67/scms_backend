-- Core identity tables: tenants, users, units, unit_residents.
-- Based on SCMS Data Layer Specification Part B section 2, with these changes:
--   * users has no password_hash / mfa_secret: credentials live in Keycloak (users.keycloak_id links the two)
--   * unique email/phone ignore soft-deleted rows
--   * unit uniqueness treats a NULL block as a value (landed property)
--   * last_login_ip is text rather than INET

CREATE TABLE tenants (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_code         VARCHAR(50)  NOT NULL UNIQUE,
    tenant_name         VARCHAR(200) NOT NULL,
    tenant_type         VARCHAR(50)  NOT NULL CHECK (tenant_type IN ('condominium', 'apartment', 'landed_gated', 'township')),
    address_line1       VARCHAR(200) NOT NULL,
    address_line2       VARCHAR(200),
    city                VARCHAR(100) NOT NULL,
    state               VARCHAR(100) NOT NULL,
    postal_code         VARCHAR(20)  NOT NULL,
    country             VARCHAR(2)   NOT NULL DEFAULT 'MY',
    phone               VARCHAR(20),
    email               VARCHAR(255),
    website             VARCHAR(255),
    logo_url            VARCHAR(500),
    timezone            VARCHAR(50)  NOT NULL DEFAULT 'Asia/Kuala_Lumpur',
    currency            VARCHAR(3)   NOT NULL DEFAULT 'MYR',
    total_units         INTEGER      NOT NULL,
    total_blocks        INTEGER,
    total_floors        INTEGER,
    subscription_plan   VARCHAR(50)  NOT NULL CHECK (subscription_plan IN ('starter', 'standard', 'professional', 'enterprise')),
    subscription_status VARCHAR(20)  NOT NULL DEFAULT 'active',
    subscription_start  DATE         NOT NULL,
    subscription_end    DATE,
    settings            JSONB        NOT NULL DEFAULT '{}',
    features_enabled    JSONB        NOT NULL DEFAULT '{}',
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    deleted_at          TIMESTAMPTZ
);
CREATE INDEX idx_tenants_status ON tenants (subscription_status);

CREATE TABLE users (
    id                       UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id                UUID         NOT NULL REFERENCES tenants (id),
    keycloak_id              UUID UNIQUE,                 -- Keycloak user id (JWT "sub"); set on first login
    email                    VARCHAR(255) NOT NULL,
    phone                    VARCHAR(20)  NOT NULL,
    full_name                VARCHAR(100) NOT NULL,
    ic_number_encrypted      TEXT,
    ic_hash                  VARCHAR(64),
    role                     VARCHAR(50)  NOT NULL CHECK (role IN ('super_admin', 'management_admin', 'finance_officer', 'supervisor', 'guard', 'resident', 'tenant', 'vendor')),
    status                   VARCHAR(20)  NOT NULL DEFAULT 'pending' CHECK (status IN ('active', 'inactive', 'pending', 'suspended')),
    profile_photo_url        VARCHAR(500),
    email_verified_at        TIMESTAMPTZ,
    phone_verified_at        TIMESTAMPTZ,
    last_login_at            TIMESTAMPTZ,
    last_login_ip            VARCHAR(45),
    last_login_device        VARCHAR(255),
    failed_login_count       INTEGER      NOT NULL DEFAULT 0,
    locked_until             TIMESTAMPTZ,
    notification_preferences JSONB        NOT NULL DEFAULT '{}',
    language                 VARCHAR(5)   NOT NULL DEFAULT 'en',
    emergency_contact_name   VARCHAR(100),
    emergency_contact_phone  VARCHAR(20),
    access_start_date        DATE,
    access_end_date          DATE,
    created_at               TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at               TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    deleted_at               TIMESTAMPTZ
);
CREATE UNIQUE INDEX uq_users_tenant_email ON users (tenant_id, lower(email)) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX uq_users_tenant_phone ON users (tenant_id, phone) WHERE deleted_at IS NULL;
CREATE INDEX idx_users_role ON users (tenant_id, role);
CREATE INDEX idx_users_status ON users (tenant_id, status);

CREATE TABLE units (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id               UUID        NOT NULL REFERENCES tenants (id),
    unit_number             VARCHAR(20) NOT NULL,
    block                   VARCHAR(50),
    floor                   INTEGER,
    unit_type               VARCHAR(50) NOT NULL,
    built_up_sqft           DECIMAL(10, 2),
    share_units             INTEGER     NOT NULL DEFAULT 1,
    parking_lots            INTEGER     NOT NULL DEFAULT 1,
    parking_bay_numbers     VARCHAR[]   NOT NULL DEFAULT '{}',
    occupancy_status        VARCHAR(20) NOT NULL DEFAULT 'vacant' CHECK (occupancy_status IN ('vacant', 'owner_occupied', 'tenanted')),
    owner_user_id           UUID REFERENCES users (id),
    max_residents           INTEGER     NOT NULL DEFAULT 6,
    max_vehicles            INTEGER     NOT NULL DEFAULT 2,
    monthly_maintenance_fee DECIMAL(10, 2),
    monthly_sinking_fund    DECIMAL(10, 2),
    utility_account_no      VARCHAR(50),
    meter_number            VARCHAR(50),
    water_meter_number      VARCHAR(50),
    notes                   TEXT,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at              TIMESTAMPTZ,
    CONSTRAINT uq_units_tenant_number_block UNIQUE NULLS NOT DISTINCT (tenant_id, unit_number, block)
);
CREATE INDEX idx_units_block ON units (tenant_id, block);
CREATE INDEX idx_units_owner ON units (owner_user_id);

CREATE TABLE unit_residents (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id     UUID        NOT NULL REFERENCES tenants (id),
    unit_id       UUID        NOT NULL REFERENCES units (id),
    user_id       UUID        NOT NULL REFERENCES users (id),
    resident_type VARCHAR(20) NOT NULL CHECK (resident_type IN ('owner', 'tenant', 'family_member', 'helper')),
    is_primary    BOOLEAN     NOT NULL DEFAULT false,
    move_in_date  DATE,
    move_out_date DATE,
    status        VARCHAR(20) NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'inactive', 'pending')),
    permissions   JSONB       NOT NULL DEFAULT '{}',
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (unit_id, user_id)
);
CREATE INDEX idx_unit_residents_tenant ON unit_residents (tenant_id);
CREATE INDEX idx_unit_residents_user ON unit_residents (user_id);
