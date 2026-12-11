INSERT INTO billing_product_catalog (code, name, credits_amount, product_type) VALUES
    ('topup_150',  'Top-up 150',   150, 'ONE_TIME'),
    ('topup_300',  'Top-up 300',   330, 'ONE_TIME'),
    ('topup_600',  'Top-up 600',   690, 'ONE_TIME'),
    ('topup_1500', 'Top-up 1500', 1800, 'ONE_TIME')
ON CONFLICT (code) DO NOTHING;

INSERT INTO chargebee_price_mapping (chargebee_item_price_id, internal_product_code, grant_trigger, currency_code) VALUES
    ('topup_150-USD',  'topup_150',  'PAYMENT_SUCCEEDED', 'USD'),
    ('topup_300-USD',  'topup_300',  'PAYMENT_SUCCEEDED', 'USD'),
    ('topup_600-USD',  'topup_600',  'PAYMENT_SUCCEEDED', 'USD'),
    ('topup_1500-USD', 'topup_1500', 'PAYMENT_SUCCEEDED', 'USD')
ON CONFLICT (chargebee_item_price_id, grant_trigger) DO NOTHING;

UPDATE billing_product_catalog
   SET is_active = false
 WHERE code IN ('topup_50', 'topup_100', 'topup_200', 'topup_500');

UPDATE chargebee_price_mapping
   SET is_active = false
 WHERE internal_product_code IN ('topup_50', 'topup_100', 'topup_200', 'topup_500');
