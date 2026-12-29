ALTER TABLE consumption_discount_rule MODIFY COLUMN pay_percent DECIMAL(5, 2) NULL;
ALTER TABLE consumption_discount_rule ADD COLUMN reduction_amount DECIMAL(19, 2);
ALTER TABLE consumption_discount_rule ADD COLUMN minimum_spend DECIMAL(19, 2);
ALTER TABLE consumption_discount_rule ADD COLUMN window_days INTEGER;
ALTER TABLE consumption_discount_rule ADD CONSTRAINT chk_discount_benefit CHECK (
    (pay_percent IS NOT NULL AND reduction_amount IS NULL)
    OR (pay_percent IS NULL AND reduction_amount IS NOT NULL AND reduction_amount > 0 AND minimum_spend IS NOT NULL)
);
ALTER TABLE consumption_discount_rule ADD CONSTRAINT chk_discount_threshold CHECK (
    (minimum_spend IS NULL OR minimum_spend > 0)
    AND (window_days IS NULL OR (minimum_spend IS NOT NULL AND window_days BETWEEN 1 AND 365))
);
