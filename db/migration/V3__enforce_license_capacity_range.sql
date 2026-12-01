ALTER TABLE colleges
ALTER COLUMN license_capacity SET DEFAULT 5;

ALTER TABLE colleges
DROP CONSTRAINT chk_college_license_capacity;

ALTER TABLE colleges
ADD CONSTRAINT chk_college_license_capacity CHECK (license_capacity BETWEEN 5 AND 100);
