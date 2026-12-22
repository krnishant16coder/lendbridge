-- =====================================================================
-- LendBridge V2 - Independent financial ledgers
--   * Funds received from Funds Providers (provider ledger)
--   * Funds disbursed to Funds Recipients (recipient ledger)
-- The two ledgers intentionally share NO foreign keys with each other.
-- =====================================================================

-- ---------------------------------------------------------------------
-- Funds Received (provider ledger)
-- ---------------------------------------------------------------------
CREATE TABLE funds_received (
    id                  BIGINT        NOT NULL AUTO_INCREMENT,
    provider_user_id    BIGINT        NOT NULL,
    amount_provided     DECIMAL(19, 2) NOT NULL,
    date_received       DATE          NOT NULL,
    annual_rate         DECIMAL(7, 4) NOT NULL,
    tenure_months       INT           NOT NULL,
    first_due_date      DATE          NOT NULL,
    calculation_method  VARCHAR(30)   NOT NULL,
    status              VARCHAR(20)   NOT NULL,
    remarks             VARCHAR(500)  NULL,
    schedule_version    INT           NOT NULL DEFAULT 1,
    posted_by           BIGINT        NULL,
    posted_at           DATETIME(6)   NULL,
    cancelled_by        BIGINT        NULL,
    cancelled_at        DATETIME(6)   NULL,
    created_by          BIGINT        NOT NULL,
    created_at          DATETIME(6)   NOT NULL,
    updated_at          DATETIME(6)   NOT NULL,
    version             BIGINT        NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_funds_received_provider (provider_user_id, status),
    KEY idx_funds_received_status (status, date_received),
    CONSTRAINT fk_funds_received_provider FOREIGN KEY (provider_user_id) REFERENCES users (id),
    CONSTRAINT fk_funds_received_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT fk_funds_received_posted_by FOREIGN KEY (posted_by) REFERENCES users (id),
    CONSTRAINT fk_funds_received_cancelled_by FOREIGN KEY (cancelled_by) REFERENCES users (id),
    CONSTRAINT chk_funds_received_amount CHECK (amount_provided > 0),
    CONSTRAINT chk_funds_received_rate CHECK (annual_rate >= 0 AND annual_rate <= 100),
    CONSTRAINT chk_funds_received_tenure CHECK (tenure_months BETWEEN 1 AND 600),
    CONSTRAINT chk_funds_received_status CHECK (status IN ('DRAFT', 'ACTIVE', 'COMPLETED', 'CANCELLED')),
    CONSTRAINT chk_funds_received_method CHECK (calculation_method = 'REDUCING_BALANCE')
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE provider_due_schedules (
    id                       BIGINT         NOT NULL AUTO_INCREMENT,
    funds_received_id        BIGINT         NOT NULL,
    schedule_version         INT            NOT NULL DEFAULT 1,
    installment_number       INT            NOT NULL,
    due_date                 DATE           NOT NULL,
    opening_principal        DECIMAL(19, 2) NOT NULL,
    scheduled_amount         DECIMAL(19, 2) NOT NULL,
    principal_component      DECIMAL(19, 2) NOT NULL,
    accrued_amount_component DECIMAL(19, 2) NOT NULL,
    closing_principal        DECIMAL(19, 2) NOT NULL,
    paid_amount              DECIMAL(19, 2) NOT NULL DEFAULT 0.00,
    remaining_amount         DECIMAL(19, 2) NOT NULL,
    payment_status           VARCHAR(20)    NOT NULL,
    created_at               DATETIME(6)    NOT NULL,
    updated_at               DATETIME(6)    NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_provider_schedule_installment (funds_received_id, schedule_version, installment_number),
    KEY idx_provider_schedule_due (due_date, payment_status),
    KEY idx_provider_schedule_record (funds_received_id, due_date),
    CONSTRAINT fk_provider_schedule_record FOREIGN KEY (funds_received_id) REFERENCES funds_received (id),
    CONSTRAINT chk_provider_schedule_paid CHECK (paid_amount >= 0 AND remaining_amount >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE provider_payments (
    id                  BIGINT         NOT NULL AUTO_INCREMENT,
    provider_user_id    BIGINT         NOT NULL,
    funds_received_id   BIGINT         NOT NULL,
    payment_date        DATE           NOT NULL,
    amount              DECIMAL(19, 2) NOT NULL,
    reference           VARCHAR(100)   NULL,
    method              VARCHAR(30)    NOT NULL,
    remarks             VARCHAR(500)   NULL,
    status              VARCHAR(20)    NOT NULL DEFAULT 'POSTED',
    created_by          BIGINT         NOT NULL,
    created_at          DATETIME(6)    NOT NULL,
    reversed_by         BIGINT         NULL,
    reversed_at         DATETIME(6)    NULL,
    reversal_reason     VARCHAR(500)   NULL,
    version             BIGINT         NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_provider_payments_record (funds_received_id),
    KEY idx_provider_payments_provider (provider_user_id, payment_date),
    KEY idx_provider_payments_date (payment_date),
    CONSTRAINT fk_provider_payments_provider FOREIGN KEY (provider_user_id) REFERENCES users (id),
    CONSTRAINT fk_provider_payments_record FOREIGN KEY (funds_received_id) REFERENCES funds_received (id),
    CONSTRAINT fk_provider_payments_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT fk_provider_payments_reversed_by FOREIGN KEY (reversed_by) REFERENCES users (id),
    CONSTRAINT chk_provider_payments_amount CHECK (amount > 0),
    CONSTRAINT chk_provider_payments_status CHECK (status IN ('POSTED', 'REVERSED'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE provider_payment_allocations (
    id                      BIGINT         NOT NULL AUTO_INCREMENT,
    payment_id              BIGINT         NOT NULL,
    schedule_id             BIGINT         NOT NULL,
    installment_number      INT            NOT NULL,
    amount_allocated        DECIMAL(19, 2) NOT NULL,
    reversed                BIT(1)         NOT NULL DEFAULT b'0',
    reversed_at             DATETIME(6)    NULL,
    created_at              DATETIME(6)    NOT NULL,
    PRIMARY KEY (id),
    KEY idx_provider_alloc_payment (payment_id),
    KEY idx_provider_alloc_schedule (schedule_id),
    CONSTRAINT fk_provider_alloc_payment FOREIGN KEY (payment_id) REFERENCES provider_payments (id),
    CONSTRAINT fk_provider_alloc_schedule FOREIGN KEY (schedule_id) REFERENCES provider_due_schedules (id),
    CONSTRAINT chk_provider_alloc_amount CHECK (amount_allocated > 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- ---------------------------------------------------------------------
-- Funds Disbursed (recipient ledger)
-- ---------------------------------------------------------------------
CREATE TABLE funds_disbursed (
    id                  BIGINT         NOT NULL AUTO_INCREMENT,
    recipient_user_id   BIGINT         NOT NULL,
    amount_disbursed    DECIMAL(19, 2) NOT NULL,
    disbursement_date   DATE           NOT NULL,
    annual_rate         DECIMAL(7, 4)  NOT NULL,
    tenure_months       INT            NOT NULL,
    first_due_date      DATE           NOT NULL,
    calculation_method  VARCHAR(30)    NOT NULL,
    status              VARCHAR(20)    NOT NULL,
    remarks             VARCHAR(500)   NULL,
    schedule_version    INT            NOT NULL DEFAULT 1,
    posted_by           BIGINT         NULL,
    posted_at           DATETIME(6)    NULL,
    cancelled_by        BIGINT         NULL,
    cancelled_at        DATETIME(6)    NULL,
    created_by          BIGINT         NOT NULL,
    created_at          DATETIME(6)    NOT NULL,
    updated_at          DATETIME(6)    NOT NULL,
    version             BIGINT         NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_funds_disbursed_recipient (recipient_user_id, status),
    KEY idx_funds_disbursed_status (status, disbursement_date),
    CONSTRAINT fk_funds_disbursed_recipient FOREIGN KEY (recipient_user_id) REFERENCES users (id),
    CONSTRAINT fk_funds_disbursed_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT fk_funds_disbursed_posted_by FOREIGN KEY (posted_by) REFERENCES users (id),
    CONSTRAINT fk_funds_disbursed_cancelled_by FOREIGN KEY (cancelled_by) REFERENCES users (id),
    CONSTRAINT chk_funds_disbursed_amount CHECK (amount_disbursed > 0),
    CONSTRAINT chk_funds_disbursed_rate CHECK (annual_rate >= 0 AND annual_rate <= 100),
    CONSTRAINT chk_funds_disbursed_tenure CHECK (tenure_months BETWEEN 1 AND 600),
    CONSTRAINT chk_funds_disbursed_status CHECK (status IN ('DRAFT', 'ACTIVE', 'COMPLETED', 'CANCELLED')),
    CONSTRAINT chk_funds_disbursed_method CHECK (calculation_method = 'REDUCING_BALANCE')
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE recipient_due_schedules (
    id                       BIGINT         NOT NULL AUTO_INCREMENT,
    funds_disbursed_id       BIGINT         NOT NULL,
    schedule_version         INT            NOT NULL DEFAULT 1,
    installment_number       INT            NOT NULL,
    due_date                 DATE           NOT NULL,
    opening_principal        DECIMAL(19, 2) NOT NULL,
    scheduled_amount         DECIMAL(19, 2) NOT NULL,
    principal_component      DECIMAL(19, 2) NOT NULL,
    accrued_amount_component DECIMAL(19, 2) NOT NULL,
    closing_principal        DECIMAL(19, 2) NOT NULL,
    paid_amount              DECIMAL(19, 2) NOT NULL DEFAULT 0.00,
    remaining_amount         DECIMAL(19, 2) NOT NULL,
    payment_status           VARCHAR(20)    NOT NULL,
    created_at               DATETIME(6)    NOT NULL,
    updated_at               DATETIME(6)    NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_recipient_schedule_installment (funds_disbursed_id, schedule_version, installment_number),
    KEY idx_recipient_schedule_due (due_date, payment_status),
    KEY idx_recipient_schedule_record (funds_disbursed_id, due_date),
    CONSTRAINT fk_recipient_schedule_record FOREIGN KEY (funds_disbursed_id) REFERENCES funds_disbursed (id),
    CONSTRAINT chk_recipient_schedule_paid CHECK (paid_amount >= 0 AND remaining_amount >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE recipient_payments (
    id                   BIGINT         NOT NULL AUTO_INCREMENT,
    recipient_user_id    BIGINT         NOT NULL,
    funds_disbursed_id   BIGINT         NOT NULL,
    payment_date         DATE           NOT NULL,
    amount               DECIMAL(19, 2) NOT NULL,
    reference            VARCHAR(100)   NULL,
    method               VARCHAR(30)    NOT NULL,
    remarks              VARCHAR(500)   NULL,
    status               VARCHAR(20)    NOT NULL DEFAULT 'POSTED',
    created_by           BIGINT         NOT NULL,
    created_at           DATETIME(6)    NOT NULL,
    reversed_by          BIGINT         NULL,
    reversed_at          DATETIME(6)    NULL,
    reversal_reason      VARCHAR(500)   NULL,
    version              BIGINT         NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_recipient_payments_record (funds_disbursed_id),
    KEY idx_recipient_payments_recipient (recipient_user_id, payment_date),
    KEY idx_recipient_payments_date (payment_date),
    CONSTRAINT fk_recipient_payments_recipient FOREIGN KEY (recipient_user_id) REFERENCES users (id),
    CONSTRAINT fk_recipient_payments_record FOREIGN KEY (funds_disbursed_id) REFERENCES funds_disbursed (id),
    CONSTRAINT fk_recipient_payments_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT fk_recipient_payments_reversed_by FOREIGN KEY (reversed_by) REFERENCES users (id),
    CONSTRAINT chk_recipient_payments_amount CHECK (amount > 0),
    CONSTRAINT chk_recipient_payments_status CHECK (status IN ('POSTED', 'REVERSED'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE recipient_payment_allocations (
    id                      BIGINT         NOT NULL AUTO_INCREMENT,
    payment_id              BIGINT         NOT NULL,
    schedule_id             BIGINT         NOT NULL,
    installment_number      INT            NOT NULL,
    amount_allocated        DECIMAL(19, 2) NOT NULL,
    reversed                BIT(1)         NOT NULL DEFAULT b'0',
    reversed_at             DATETIME(6)    NULL,
    created_at              DATETIME(6)    NOT NULL,
    PRIMARY KEY (id),
    KEY idx_recipient_alloc_payment (payment_id),
    KEY idx_recipient_alloc_schedule (schedule_id),
    CONSTRAINT fk_recipient_alloc_payment FOREIGN KEY (payment_id) REFERENCES recipient_payments (id),
    CONSTRAINT fk_recipient_alloc_schedule FOREIGN KEY (schedule_id) REFERENCES recipient_due_schedules (id),
    CONSTRAINT chk_recipient_alloc_amount CHECK (amount_allocated > 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
