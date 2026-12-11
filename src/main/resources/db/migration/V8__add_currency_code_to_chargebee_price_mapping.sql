ALTER TABLE chargebee_price_mapping
    ADD COLUMN currency_code VARCHAR(3) NOT NULL DEFAULT 'USD';