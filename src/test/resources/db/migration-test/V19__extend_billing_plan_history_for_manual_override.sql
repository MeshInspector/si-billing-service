ALTER TABLE billing_plan_history
    ALTER COLUMN plan_code DROP NOT NULL;

ALTER TABLE billing_plan_history
    ADD COLUMN actor_user_uid UUID,
    ADD COLUMN idempotency_key VARCHAR(255);

CREATE UNIQUE INDEX ux_billing_plan_history_idempotency_key
    ON billing_plan_history(idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE INDEX ix_billing_plan_history_actor_user_uid
    ON billing_plan_history(actor_user_uid)
    WHERE actor_user_uid IS NOT NULL;
