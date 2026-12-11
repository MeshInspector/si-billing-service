INSERT INTO billing_product_catalog (code, name, credits_amount, product_type) VALUES
    ('pay_as_you_go', 'Pay As You Go', 50, 'PAY_AS_YOU_GO')
ON CONFLICT (code) DO NOTHING;
