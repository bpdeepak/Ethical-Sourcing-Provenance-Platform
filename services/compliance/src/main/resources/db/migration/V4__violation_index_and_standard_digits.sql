CREATE INDEX rule_violation_by_rule_key ON rule_violation (rule_id, dedupe_key);

-- standards such as SA8000 carry digits
ALTER TABLE audit DROP CONSTRAINT audit_standard_check;
ALTER TABLE audit ADD CONSTRAINT audit_standard_check CHECK (standard ~ '^[A-Z][A-Z0-9_]{1,31}$');
