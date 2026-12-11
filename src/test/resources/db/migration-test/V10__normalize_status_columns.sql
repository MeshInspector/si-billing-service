UPDATE billing_account SET access_status = 'ACTIVE' WHERE access_status = 'active';
UPDATE billing_account SET access_status = 'INACTIVE' WHERE access_status IN ('inactive', 'blocked', 'limited');

UPDATE billing_account SET current_plan_status = 'ACTIVE' WHERE current_plan_status = 'active';
UPDATE billing_account SET current_plan_status = 'CANCELLED' WHERE current_plan_status = 'cancelled';
UPDATE billing_account SET current_plan_status = 'INACTIVE' WHERE current_plan_status = 'inactive';

UPDATE billing_subscription SET status = 'ACTIVE' WHERE status = 'active';
UPDATE billing_subscription SET status = 'TRIAL' WHERE status = 'in_trial';
UPDATE billing_subscription SET status = 'CANCELLED' WHERE status IN ('cancelled', 'non_renewing');
UPDATE billing_subscription SET status = 'INACTIVE' WHERE status IN ('inactive', 'paused', 'future', 'transferred');

UPDATE billing_plan_history SET subscription_status = 'ACTIVE' WHERE subscription_status = 'active';
UPDATE billing_plan_history SET subscription_status = 'TRIAL' WHERE subscription_status = 'in_trial';
UPDATE billing_plan_history SET subscription_status = 'CANCELLED' WHERE subscription_status IN ('cancelled', 'non_renewing');
UPDATE billing_plan_history SET subscription_status = 'INACTIVE' WHERE subscription_status IN ('inactive', 'paused', 'future', 'transferred');

ALTER TABLE billing_account ALTER COLUMN access_status SET DEFAULT 'INACTIVE';
ALTER TABLE billing_account ALTER COLUMN current_plan_status SET DEFAULT 'INACTIVE';
