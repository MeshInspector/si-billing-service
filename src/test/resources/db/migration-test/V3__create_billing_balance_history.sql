CREATE TABLE billing_balance_history (
    id BIGSERIAL PRIMARY KEY,
    billing_account_id BIGINT NOT NULL REFERENCES billing_account(id) ON DELETE CASCADE,
    operation_type VARCHAR(50) NOT NULL,
    amount_delta NUMERIC NOT NULL,
    balance_before NUMERIC NOT NULL,
    balance_after NUMERIC NOT NULL,
    source_type VARCHAR(50) NOT NULL,
    source_ref VARCHAR(255), -- invoice id / subscription id / request id / manual op id
    actor_user_uid VARCHAR(255),
    product_code VARCHAR(100),
    idempotency_key VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX ux_billing_balance_history_idempotency_key
    ON billing_balance_history(idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE INDEX ix_billing_balance_history_account_created
    ON billing_balance_history(billing_account_id, created_at DESC);

CREATE INDEX ix_billing_balance_history_actor_user_uid
    ON billing_balance_history(actor_user_uid)
    WHERE actor_user_uid IS NOT NULL;