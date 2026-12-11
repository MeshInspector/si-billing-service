INSERT INTO billing_product_catalog (code, name, credits_amount, product_type) VALUES
    ('test_1',  'Test 1 (Monthly)', 1, 'SUBSCRIPTION'), -- Only for testing purposes (should be hidden on UI for all the clients)
    ('topup_1', 'Top-up 1',         1, 'ONE_TIME'); -- Only for testing purposes (should be hidden on UI for all the clients)

INSERT INTO chargebee_price_mapping (chargebee_item_price_id, internal_product_code, grant_trigger, currency_code) VALUES
    ('test_1-USD-Monthly', 'test_1',  'SUBSCRIPTION_CREATED', 'USD'), -- Only for testing purposes (should be hidden on UI for all the clients)
    ('topup_1-USD',        'topup_1', 'PAYMENT_SUCCEEDED',    'USD'); -- Only for testing purposes (should be hidden on UI for all the clients)