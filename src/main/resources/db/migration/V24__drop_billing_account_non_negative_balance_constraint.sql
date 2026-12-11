ALTER TABLE billing_account
    DROP CONSTRAINT IF EXISTS chk_billing_account_current_balance_non_negative;
