-- =====================================================================
-- LendBridge V1 - Core security, identity, KYC and platform tables
-- =====================================================================

CREATE TABLE roles (
    id          BIGINT      NOT NULL,
    name        VARCHAR(50) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_roles_name (name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE users (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    email           VARCHAR(255) NOT NULL,
    password_hash   VARCHAR(100) NOT NULL,
    full_name       VARCHAR(150) NOT NULL,
    phone           VARCHAR(30)  NULL,
    status          VARCHAR(20)  NOT NULL,
    last_login_at   DATETIME(6)  NULL,
    created_at      DATETIME(6)  NOT NULL,
    updated_at      DATETIME(6)  NOT NULL,
    version         BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_users_email (email),
    CONSTRAINT chk_users_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE user_roles (
    user_id     BIGINT      NOT NULL,
    role_id     BIGINT      NOT NULL,
    created_at  DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (user_id, role_id),
    KEY idx_user_roles_role (role_id),
    CONSTRAINT fk_user_roles_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_user_roles_role FOREIGN KEY (role_id) REFERENCES roles (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE refresh_tokens (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    user_id         BIGINT       NOT NULL,
    token_hash      VARCHAR(64)  NOT NULL,
    client_type     VARCHAR(10)  NOT NULL,
    expires_at      DATETIME(6)  NOT NULL,
    revoked_at      DATETIME(6)  NULL,
    replaced_by_id  BIGINT       NULL,
    created_at      DATETIME(6)  NOT NULL,
    created_ip      VARCHAR(64)  NULL,
    user_agent      VARCHAR(255) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_refresh_tokens_hash (token_hash),
    KEY idx_refresh_tokens_user (user_id, expires_at),
    CONSTRAINT fk_refresh_tokens_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT chk_refresh_client_type CHECK (client_type IN ('WEB', 'MOBILE'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE password_reset_tokens (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    user_id     BIGINT      NOT NULL,
    token_hash  VARCHAR(64) NOT NULL,
    expires_at  DATETIME(6) NOT NULL,
    used_at     DATETIME(6) NULL,
    created_at  DATETIME(6) NOT NULL,
    created_ip  VARCHAR(64) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_password_reset_tokens_hash (token_hash),
    KEY idx_password_reset_tokens_user (user_id),
    CONSTRAINT fk_password_reset_tokens_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE invitations (
    id                    BIGINT       NOT NULL AUTO_INCREMENT,
    name                  VARCHAR(150) NOT NULL,
    email                 VARCHAR(255) NOT NULL,
    role_id               BIGINT       NOT NULL,
    token_hash            VARCHAR(64)  NOT NULL,
    status                VARCHAR(20)  NOT NULL,
    expires_at            DATETIME(6)  NOT NULL,
    accepted_at           DATETIME(6)  NULL,
    accepted_by_user_id   BIGINT       NULL,
    revoked_at            DATETIME(6)  NULL,
    revoked_by            BIGINT       NULL,
    invited_by            BIGINT       NOT NULL,
    created_at            DATETIME(6)  NOT NULL,
    updated_at            DATETIME(6)  NOT NULL,
    version               BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_invitations_token (token_hash),
    KEY idx_invitations_email (email, status),
    KEY idx_invitations_status (status, expires_at),
    CONSTRAINT fk_invitations_role FOREIGN KEY (role_id) REFERENCES roles (id),
    CONSTRAINT fk_invitations_invited_by FOREIGN KEY (invited_by) REFERENCES users (id),
    CONSTRAINT fk_invitations_accepted_by FOREIGN KEY (accepted_by_user_id) REFERENCES users (id),
    CONSTRAINT fk_invitations_revoked_by FOREIGN KEY (revoked_by) REFERENCES users (id),
    CONSTRAINT chk_invitations_status CHECK (status IN ('PENDING', 'ACCEPTED', 'EXPIRED', 'REVOKED'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE user_kyc (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    user_id             BIGINT       NOT NULL,
    full_name           VARCHAR(150) NOT NULL,
    date_of_birth       DATE         NOT NULL,
    phone               VARCHAR(30)  NOT NULL,
    address             VARCHAR(500) NOT NULL,
    id_document_type    VARCHAR(30)  NOT NULL,
    id_document_number  VARCHAR(60)  NOT NULL,
    status              VARCHAR(20)  NOT NULL,
    rejection_reason    VARCHAR(500) NULL,
    submitted_at        DATETIME(6)  NOT NULL,
    reviewed_by         BIGINT       NULL,
    reviewed_at         DATETIME(6)  NULL,
    created_at          DATETIME(6)  NOT NULL,
    updated_at          DATETIME(6)  NOT NULL,
    version             BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_kyc_user (user_id),
    KEY idx_user_kyc_status (status, submitted_at),
    CONSTRAINT fk_user_kyc_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_user_kyc_reviewed_by FOREIGN KEY (reviewed_by) REFERENCES users (id),
    CONSTRAINT chk_user_kyc_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE kyc_documents (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    kyc_id              BIGINT       NOT NULL,
    original_file_name  VARCHAR(255) NOT NULL,
    stored_file_name    VARCHAR(255) NOT NULL,
    content_type        VARCHAR(100) NOT NULL,
    file_size           BIGINT       NOT NULL,
    document_type       VARCHAR(50)  NOT NULL,
    uploaded_at         DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    KEY idx_kyc_documents_kyc (kyc_id),
    CONSTRAINT fk_kyc_documents_kyc FOREIGN KEY (kyc_id) REFERENCES user_kyc (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE kyc_reviews (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    kyc_id          BIGINT       NOT NULL,
    action          VARCHAR(20)  NOT NULL,
    actor_user_id   BIGINT       NULL,
    reason          VARCHAR(500) NULL,
    created_at      DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    KEY idx_kyc_reviews_kyc (kyc_id),
    CONSTRAINT fk_kyc_reviews_kyc FOREIGN KEY (kyc_id) REFERENCES user_kyc (id) ON DELETE CASCADE,
    CONSTRAINT fk_kyc_reviews_actor FOREIGN KEY (actor_user_id) REFERENCES users (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE system_settings (
    setting_key     VARCHAR(100)  NOT NULL,
    setting_value   VARCHAR(1000) NOT NULL,
    description     VARCHAR(255)  NULL,
    updated_by      BIGINT        NULL,
    updated_at      DATETIME(6)   NOT NULL,
    PRIMARY KEY (setting_key),
    CONSTRAINT fk_system_settings_updated_by FOREIGN KEY (updated_by) REFERENCES users (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE audit_logs (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    actor_user_id   BIGINT       NULL,
    actor_email     VARCHAR(255) NULL,
    action          VARCHAR(60)  NOT NULL,
    entity_type     VARCHAR(50)  NULL,
    entity_id       BIGINT       NULL,
    summary         VARCHAR(500) NOT NULL,
    metadata        VARCHAR(4000) NULL,
    ip_address      VARCHAR(64)  NULL,
    request_id      VARCHAR(64)  NULL,
    created_at      DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    KEY idx_audit_logs_created (created_at),
    KEY idx_audit_logs_action (action),
    KEY idx_audit_logs_entity (entity_type, entity_id),
    KEY idx_audit_logs_actor (actor_user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE notifications (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    user_id         BIGINT       NOT NULL,
    type            VARCHAR(50)  NOT NULL,
    title           VARCHAR(150) NOT NULL,
    message         VARCHAR(500) NOT NULL,
    entity_type     VARCHAR(50)  NULL,
    entity_id       BIGINT       NULL,
    dedupe_key      VARCHAR(120) NULL,
    read_at         DATETIME(6)  NULL,
    created_at      DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_notifications_user_dedupe (user_id, dedupe_key),
    KEY idx_notifications_user (user_id, read_at, created_at),
    CONSTRAINT fk_notifications_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
