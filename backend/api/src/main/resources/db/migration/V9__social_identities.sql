ALTER TABLE users DROP CHECK ck_users_provider,
    ADD CONSTRAINT ck_users_provider CHECK (provider IN ('GOOGLE', 'EMAIL', 'SOCIAL'));

CREATE TABLE auth_social_identities (
    provider VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    provider_subject VARCHAR(255) COLLATE utf8mb4_0900_bin NOT NULL,
    user_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (provider, provider_subject),
    CONSTRAINT uq_auth_social_user_provider UNIQUE (user_id, provider),
    CONSTRAINT ck_auth_social_provider CHECK (provider IN ('GOOGLE', 'NAVER', 'KAKAO')),
    CONSTRAINT fk_auth_social_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO auth_social_identities (provider, provider_subject, user_id)
SELECT 'GOOGLE', provider_subject, id FROM users WHERE provider = 'GOOGLE';
