ALTER TABLE colleges
ADD COLUMN IF NOT EXISTS college_code VARCHAR(20),
ADD COLUMN IF NOT EXISTS updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP;

UPDATE colleges
SET college_code = CASE college_id
    WHEN 1 THEN 'CST'
    WHEN 2 THEN 'CBE'
    ELSE 'COL-' || college_id
END
WHERE college_code IS NULL;

ALTER TABLE colleges
ALTER COLUMN college_code SET NOT NULL;

ALTER TABLE colleges
ADD CONSTRAINT uq_colleges_code UNIQUE (college_code);

ALTER TABLE students
ADD COLUMN IF NOT EXISTS password_hash VARCHAR(100),
ADD COLUMN IF NOT EXISTS role VARCHAR(20) NOT NULL DEFAULT 'STUDENT';

UPDATE students
SET password_hash = '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy'
WHERE password_hash IS NULL;

ALTER TABLE students
ALTER COLUMN password_hash SET NOT NULL;

ALTER TABLE students
ALTER COLUMN password_hash SET DEFAULT '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy';

ALTER TABLE students
ADD CONSTRAINT chk_student_role CHECK (role IN ('STUDENT', 'ADMIN'));

ALTER TABLE tools
ADD COLUMN IF NOT EXISTS category VARCHAR(100),
ADD COLUMN IF NOT EXISTS is_available BOOLEAN NOT NULL DEFAULT TRUE;

ALTER TABLE tool_sessions
ADD COLUMN IF NOT EXISTS college_id BIGINT,
ADD COLUMN IF NOT EXISTS start_time TIMESTAMP,
ADD COLUMN IF NOT EXISTS end_time TIMESTAMP;

UPDATE tool_sessions ts
SET college_id = s.college_id
FROM students s
WHERE ts.student_id = s.student_id
  AND ts.college_id IS NULL;

ALTER TABLE tool_sessions
ALTER COLUMN college_id SET NOT NULL;

ALTER TABLE tool_sessions
ADD CONSTRAINT fk_sessions_colleges
FOREIGN KEY (college_id) REFERENCES colleges (college_id);

ALTER TABLE tool_sessions
DROP CONSTRAINT IF EXISTS chk_session_status;

ALTER TABLE tool_sessions
ADD CONSTRAINT chk_session_status CHECK (
    status IN ('REQUESTED', 'APPROVED', 'REJECTED', 'ACTIVE', 'COMPLETED', 'ENDED')
);

CREATE INDEX IF NOT EXISTS idx_sessions_college_tool_status
ON tool_sessions (college_id, tool_id, status);

CREATE TABLE IF NOT EXISTS college_tool_licenses (
    college_id BIGINT NOT NULL,
    tool_id BIGINT NOT NULL,
    total_capacity INTEGER NOT NULL,
    PRIMARY KEY (college_id, tool_id),
    CONSTRAINT fk_college_tool_license_college
        FOREIGN KEY (college_id) REFERENCES colleges (college_id),
    CONSTRAINT fk_college_tool_license_tool
        FOREIGN KEY (tool_id) REFERENCES tools (tool_id),
    CONSTRAINT chk_college_tool_capacity CHECK (total_capacity BETWEEN 5 AND 100)
);
