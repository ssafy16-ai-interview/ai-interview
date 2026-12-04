-- MySQL 8.4; apply AFTER V1..V4. Forward-only authentication cutover.
-- Stop ALL old Spring Session application instances before migration.
-- Back up DB first. Existing login sessions are intentionally invalidated;
-- users must sign in again. Interview sessions/rounds/data are NOT dropped.
-- V1..V4 are immutable. Do not edit their Flyway checksums.
-- MySQL DDL is not one transaction: inspect schema before repairing failed migration.
SET NAMES utf8mb4 COLLATE utf8mb4_0900_as_cs;
SET time_zone = '+00:00';

CREATE TABLE auth_token_families (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'JWT sid; one login device family',
    user_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'Owner users.id',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT 'UTC login time',
    expires_at DATETIME(6) NOT NULL COMMENT 'Absolute family expiry; initial policy 7 days',
    revoked_at DATETIME(6) NULL COMMENT 'UTC logout/reuse/account deletion; NULL means not revoked',
    PRIMARY KEY (id),
    KEY ix_auth_family_user (user_id, revoked_at, expires_at),
    KEY ix_auth_family_expiry (expires_at),
    CONSTRAINT fk_auth_family_user FOREIGN KEY (user_id) REFERENCES users(id),
    CONSTRAINT ck_auth_family_expiry CHECK (expires_at > created_at),
    CONSTRAINT ck_auth_family_revoked CHECK (revoked_at IS NULL OR revoked_at >= created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='JWT login families; immediate revocation state';

CREATE TABLE auth_refresh_tokens (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'Refresh row ID; not the secret token',
    family_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'Login family',
    token_hash BINARY(32) NOT NULL COMMENT 'SHA-256 digest of 32 random bytes encoded as base64url; never plaintext',
    issued_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT 'UTC issue time',
    expires_at DATETIME(6) NOT NULL COMMENT 'Same absolute expiry as family; rotation does not extend',
    consumed_at DATETIME(6) NULL COMMENT 'Successful rotation time; retain until family expiry',
    revoked_at DATETIME(6) NULL COMMENT 'Optional individual revocation; family revocation takes priority',
    replaced_by_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT 'Successor token row in same family',
    PRIMARY KEY (id),
    UNIQUE KEY uq_auth_refresh_hash (token_hash),
    UNIQUE KEY uq_auth_refresh_family_id (family_id, id),
    UNIQUE KEY uq_auth_refresh_successor (replaced_by_id),
    KEY ix_auth_refresh_successor_family (family_id, replaced_by_id),
    KEY ix_auth_refresh_expiry (expires_at),
    CONSTRAINT fk_auth_refresh_family FOREIGN KEY (family_id) REFERENCES auth_token_families(id),
    CONSTRAINT fk_auth_refresh_successor FOREIGN KEY (family_id, replaced_by_id)
        REFERENCES auth_refresh_tokens(family_id, id),
    CONSTRAINT ck_auth_refresh_expiry CHECK (expires_at > issued_at),
    CONSTRAINT ck_auth_refresh_consumed CHECK (consumed_at IS NULL OR (consumed_at >= issued_at AND consumed_at < expires_at)),
    CONSTRAINT ck_auth_refresh_revoked CHECK (revoked_at IS NULL OR revoked_at >= issued_at),
    CONSTRAINT ck_auth_refresh_rotation_pair CHECK (
        (consumed_at IS NULL AND replaced_by_id IS NULL) OR
        (consumed_at IS NOT NULL AND replaced_by_id IS NOT NULL)),
    CONSTRAINT ck_auth_refresh_not_self CHECK (replaced_by_id IS NULL OR replaced_by_id <> id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='Hashed refresh tokens with single-use rotation history';

-- Remove legacy login storage only, child first. Do not recreate these tables
-- through Spring auto initialization. Cookie SESSION is cleared by the new app.
DROP TABLE spring_session_attributes;
DROP TABLE spring_session;
