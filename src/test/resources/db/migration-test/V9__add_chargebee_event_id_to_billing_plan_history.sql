ALTER TABLE billing_plan_history
    ADD COLUMN chargebee_event_id VARCHAR(255);

CREATE UNIQUE INDEX ux_billing_plan_history_chargebee_event_id
    ON billing_plan_history(chargebee_event_id)
    WHERE chargebee_event_id IS NOT NULL;
