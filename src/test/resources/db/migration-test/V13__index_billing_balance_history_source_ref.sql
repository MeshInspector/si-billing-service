CREATE INDEX ix_billing_balance_history_account_source_ref
    ON billing_balance_history(billing_account_id, source_ref, created_at DESC)
    WHERE source_ref IS NOT NULL;
