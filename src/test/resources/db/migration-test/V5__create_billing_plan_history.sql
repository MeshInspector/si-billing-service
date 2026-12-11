CREATE TABLE billing_plan_history (
    id BIGSERIAL PRIMARY KEY,
    billing_account_id BIGINT NOT NULL REFERENCES billing_account(id) ON DELETE CASCADE,
    billing_subscription_id BIGINT REFERENCES billing_subscription(id) ON DELETE SET NULL,
    plan_code VARCHAR(100) NOT NULL,
    subscription_status VARCHAR(50) NOT NULL,
    event_type VARCHAR(50) NOT NULL,
    term_start TIMESTAMPTZ,
    term_end TIMESTAMPTZ,
    source_ref VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX ix_billing_plan_history_account_created
    ON billing_plan_history(billing_account_id, created_at DESC);