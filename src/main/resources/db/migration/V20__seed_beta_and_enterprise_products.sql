INSERT INTO billing_product_catalog (code, name, credits_amount, product_type) VALUES
    ('beta',       'Beta',       0, 'BETA'),
    ('enterprise', 'Enterprise', 0, 'ENTERPRISE')
ON CONFLICT (code) DO NOTHING;

UPDATE billing_account
   SET current_plan_status = 'ACTIVE'
 WHERE current_plan_status IN ('TRIAL', 'BETA', 'ENTERPRISE');

UPDATE billing_subscription
   SET status = 'ACTIVE'
 WHERE status IN ('TRIAL', 'BETA', 'ENTERPRISE');

UPDATE billing_plan_history
   SET subscription_status = 'ACTIVE'
 WHERE subscription_status IN ('TRIAL', 'BETA', 'ENTERPRISE');
