INSERT INTO billing_product_catalog (code, name, credits_amount, product_type) VALUES
    ('test_1_daily', 'Test 1 Daily', 1, 'SUBSCRIPTION');

INSERT INTO chargebee_price_mapping (chargebee_item_price_id, internal_product_code, grant_trigger, currency_code) VALUES
    ('test_1-USD-Daily', 'test_1_daily', 'SUBSCRIPTION_CREATED', 'USD');
