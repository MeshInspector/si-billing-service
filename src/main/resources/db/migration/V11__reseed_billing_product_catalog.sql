DELETE FROM chargebee_price_mapping;
DELETE FROM billing_product_catalog;

INSERT INTO billing_product_catalog (code, name, credits_amount, product_type) VALUES
    ('practice_10', 'Practice 10 (Monthly)', 300, 'SUBSCRIPTION'),
    ('pro_15',      'Pro 15 (Monthly)',      450, 'SUBSCRIPTION'),
    ('scale_30',    'Scale 30 (Monthly)',    900, 'SUBSCRIPTION'),
    ('topup_50',    'Top-up 50',             50, 'ONE_TIME'),
    ('topup_100',   'Top-up 100',           110, 'ONE_TIME'),
    ('topup_200',   'Top-up 200',           230, 'ONE_TIME'),
    ('topup_500',   'Top-up 500',           600, 'ONE_TIME');

INSERT INTO chargebee_price_mapping (chargebee_item_price_id, internal_product_code, grant_trigger, currency_code) VALUES
    ('practice_10-USD-Monthly', 'practice_10', 'SUBSCRIPTION_CREATED', 'USD'),
    ('pro_15-USD-Monthly',      'pro_15',      'SUBSCRIPTION_CREATED', 'USD'),
    ('scale_30-USD-Monthly',    'scale_30',    'SUBSCRIPTION_CREATED', 'USD'),
    ('topup_50-USD',            'topup_50',    'PAYMENT_SUCCEEDED',    'USD'),
    ('topup_100-USD',           'topup_100',   'PAYMENT_SUCCEEDED',    'USD'),
    ('topup_200-USD',           'topup_200',   'PAYMENT_SUCCEEDED',    'USD'),
    ('topup_500-USD',           'topup_500',   'PAYMENT_SUCCEEDED',    'USD');
