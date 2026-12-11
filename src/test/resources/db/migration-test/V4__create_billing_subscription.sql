CREATE TABLE billing_subscription (
    id BIGSERIAL PRIMARY KEY,
    billing_account_id BIGINT NOT NULL REFERENCES billing_account(id) ON DELETE CASCADE,
    chargebee_subscription_id VARCHAR(255) NOT NULL UNIQUE,
    plan_code VARCHAR(100) NOT NULL,
    status VARCHAR(50) NOT NULL,
    current_term_start TIMESTAMPTZ,
    current_term_end TIMESTAMPTZ,
    cancelled_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX ix_billing_subscription_account
    ON billing_subscription(billing_account_id);