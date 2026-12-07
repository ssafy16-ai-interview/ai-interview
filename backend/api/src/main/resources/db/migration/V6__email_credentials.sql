-- Existing Google rows and all foreign-key references to users are preserved.
ALTER TABLE users DROP CHECK ck_a1_1,
    ADD CONSTRAINT ck_users_provider CHECK (provider IN ('GOOGLE', 'EMAIL'));

CREATE TABLE auth_email_credentials (
    user_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    email VARCHAR(254) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    password_hash VARCHAR(255) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (user_id),
    CONSTRAINT uq_auth_email_credentials_email UNIQUE (email),
    CONSTRAINT fk_auth_email_credentials_user FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;
