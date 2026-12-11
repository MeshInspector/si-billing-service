UPDATE billing_operation_catalog
SET operation_code = 'ai:CBCT_SEGMENTATION',
    name = 'AI: CBCT Segmentation'
WHERE operation_code = 'aiSegmentation:CBCT';

INSERT INTO billing_operation_catalog (operation_code, name, default_credits_cost) VALUES
    ('ai:ARTICULATION_V1',   'AI: Articulation v1',   0),
    ('ai:ARTICULATION_V2',   'AI: Articulation v2',   0),
    ('ai:SEGMENTATION_V1',   'AI: Segmentation v1',   0),
    ('ai:SEGMENTATION_V2',   'AI: Segmentation v2',   0),
    ('ai:CBCT_SEGMENTATION', 'AI: CBCT Segmentation', 0),
    ('ai:FINAL_POSITION',    'AI: Final Position',    0)
ON CONFLICT (operation_code) DO NOTHING;
