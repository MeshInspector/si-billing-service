ALTER TABLE billing_balance_history
    ALTER COLUMN actor_user_uid TYPE UUID USING actor_user_uid::uuid;
