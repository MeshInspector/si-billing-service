CREATE TABLE billing_operation_catalog (
    operation_code VARCHAR(64) PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    default_credits_cost NUMERIC NOT NULL CHECK (default_credits_cost >= 0),
    is_active BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE billing_operation_price_override (
    id BIGSERIAL PRIMARY KEY,
    billing_account_id BIGINT NOT NULL REFERENCES billing_account(id) ON DELETE CASCADE,
    operation_code VARCHAR(64) NOT NULL REFERENCES billing_operation_catalog(operation_code),
    credits_cost NUMERIC NOT NULL CHECK (credits_cost >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX ux_billing_operation_price_override_account_op
    ON billing_operation_price_override(billing_account_id, operation_code);
