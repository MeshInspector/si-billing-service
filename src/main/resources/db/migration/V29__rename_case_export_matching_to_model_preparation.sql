UPDATE billing_operation_catalog
SET operation_code = 'caseExport:MODEL_PREPARATION',
    name = 'Case Export: Model Preparation'
WHERE operation_code = 'caseExport:MATCHING';
