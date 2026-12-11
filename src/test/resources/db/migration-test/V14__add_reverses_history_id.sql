ALTER TABLE billing_balance_history
    ADD COLUMN reverses_history_id BIGINT NULL;

CREATE UNIQUE INDEX uniq_billing_balance_history_reverses_history_id
    ON billing_balance_history(reverses_history_id)
    WHERE reverses_history_id IS NOT NULL;
