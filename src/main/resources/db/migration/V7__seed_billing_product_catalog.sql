INSERT INTO billing_product_catalog (code, name, credits_amount, product_type) VALUES
    ('starter_500', 'Starter 500 Credits (Monthly)', 500, 'SUBSCRIPTION'),
    ('pro_1000',    'Pro 1000 Credits (Monthly)',    1000, 'SUBSCRIPTION'),
    ('topup_500',   'Top-up 500 Credits',            500, 'ONE_TIME');

INSERT INTO chargebee_price_mapping (chargebee_item_price_id, internal_product_code, grant_trigger) VALUES
    ('Starter-500-credits-USD-Monthly', 'starter_500', 'SUBSCRIPTION_CREATED'),
    ('Pro-1000-Credits-USD-Monthly',    'pro_1000',    'SUBSCRIPTION_CREATED'),
    ('topup_500-USD',                   'topup_500',   'PAYMENT_SUCCEEDED');
