CREATE TABLE billing_account (
    id BIGSERIAL PRIMARY KEY,
    account_uid UUID NOT NULL UNIQUE,
    chargebee_customer_id VARCHAR(255) UNIQUE,
    current_balance NUMERIC NOT NULL DEFAULT 0 CONSTRAINT chk_billing_account_current_balance_non_negative CHECK (current_balance >= 0),
    current_plan_code VARCHAR(100),
    current_plan_status VARCHAR(50) NOT NULL DEFAULT 'inactive',
    access_status VARCHAR(50) NOT NULL DEFAULT 'blocked',
    billing_currency_code VARCHAR(3),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_billing_account_account_uid ON billing_account (account_uid);
CREATE INDEX idx_billing_account_chargebee_customer_id ON billing_account (chargebee_customer_id);