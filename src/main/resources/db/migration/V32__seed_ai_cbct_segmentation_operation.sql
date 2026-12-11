INSERT INTO billing_operation_catalog (operation_code, name, default_credits_cost) VALUES
    ('aiSegmentation:CBCT', 'AI segmentation: CBCT', 0)
ON CONFLICT (operation_code) DO NOTHING;
