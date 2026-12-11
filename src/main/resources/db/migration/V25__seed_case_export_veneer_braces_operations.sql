INSERT INTO billing_operation_catalog (operation_code, name, default_credits_cost) VALUES
    ('caseExport:VENEER', 'Case export: Veneer', 15),
    ('caseExport:BRACES', 'Case export: Braces', 15)
ON CONFLICT (operation_code) DO NOTHING;
