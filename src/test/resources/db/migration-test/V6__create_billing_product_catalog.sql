-- Our internal catalog of billing products (subscriptions and one-time top-ups)
CREATE TABLE billing_product_catalog (
    code VARCHAR(100) PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    credits_amount NUMERIC NOT NULL,
    product_type VARCHAR(50) NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT true
);

-- Bridge table to map Chargebee item prices (chargebee_item_price_id) to our internal product codes and grant triggers
CREATE TABLE chargebee_price_mapping (
    id BIGSERIAL PRIMARY KEY,
    chargebee_item_price_id VARCHAR(255) NOT NULL,
    internal_product_code VARCHAR(100) NOT NULL REFERENCES billing_product_catalog(code),
    grant_trigger VARCHAR(50) NOT NULL, -- SUBSCRIPTION_CREATED, PAYMENT_SUCCEEDED
    is_active BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX ux_chargebee_price_mapping_price_trigger
    ON chargebee_price_mapping(chargebee_item_price_id, grant_trigger);
