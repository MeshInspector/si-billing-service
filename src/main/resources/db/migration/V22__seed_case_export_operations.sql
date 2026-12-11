INSERT INTO billing_operation_catalog (operation_code, name, default_credits_cost) VALUES
    ('caseExport:RETAINER',    'Case export: Retainer',     2),
    ('caseExport:NIGHTGUARDS', 'Case export: Nightguards',   6),
    ('caseExport:ORTHODONTIC', 'Case export: Orthodontic', 30),
    ('caseExport:ALIGNER',     'Case export: Aligner',     30)
ON CONFLICT (operation_code) DO NOTHING;