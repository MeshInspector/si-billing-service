UPDATE billing_account
   SET current_plan_code = 'pay_as_you_go'
 WHERE current_plan_code IS NULL
    OR current_plan_code = 'trial';

ALTER TABLE billing_account
    ALTER COLUMN current_plan_code SET DEFAULT 'pay_as_you_go';

ALTER TABLE billing_account
    ALTER COLUMN current_plan_code SET NOT NULL;
