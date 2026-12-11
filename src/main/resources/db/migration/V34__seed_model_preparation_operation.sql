INSERT INTO billing_operation_catalog (operation_code, name, default_credits_cost) VALUES
    ('cloud:MODEL_PREPARATION', 'Cloud: Model Preparation', 0)
ON CONFLICT (operation_code) DO NOTHING;
