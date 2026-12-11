INSERT INTO billing_operation_catalog (operation_code, name, default_credits_cost) VALUES
    ('caseExport:MATCHING', 'Case export: Matching', 0)
ON CONFLICT (operation_code) DO NOTHING;
