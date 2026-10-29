CREATE TABLE employers (
  id           BIGINT AUTO_INCREMENT PRIMARY KEY,
  name         VARCHAR(120) NOT NULL,
  payroll_day  INT NOT NULL,
  active       BOOLEAN NOT NULL DEFAULT TRUE,
  created_at   DATETIME(6) NOT NULL,
  CONSTRAINT uq_employers_name UNIQUE (name),
  CONSTRAINT ck_employers_payroll_day CHECK (payroll_day >= 1 AND payroll_day <= 28)
);

CREATE TABLE payroll_runs (
  id             BIGINT AUTO_INCREMENT PRIMARY KEY,
  employer_id    BIGINT NOT NULL,
  payroll_month  CHAR(7) NOT NULL,
  settled_count  INT NOT NULL,
  total_amount   DECIMAL(12,2) NOT NULL,
  created_at     DATETIME(6) NOT NULL,
  CONSTRAINT uq_payroll_employer_month UNIQUE (employer_id, payroll_month),
  CONSTRAINT fk_payroll_employer FOREIGN KEY (employer_id) REFERENCES employers(id)
);

-- System actor for payroll history only (EMPLOYEE so it does not satisfy "admin exists" seeding).
INSERT INTO users (email, password_hash, role, created_at)
VALUES (
  'system@salary-advance.local',
  '$2a$10$92IXUNpkjO0rOQ5byMi.Ye4oKoEa3Ro9llC/.og/at2.uheWG/igi',
  'EMPLOYEE',
  UTC_TIMESTAMP(6)
);

INSERT INTO employers (name, payroll_day, active, created_at)
SELECT DISTINCT employer_name, 1, TRUE, UTC_TIMESTAMP(6)
FROM employees;

ALTER TABLE employees ADD COLUMN employer_id BIGINT NULL;

UPDATE employees e
INNER JOIN employers emp ON emp.name = e.employer_name
SET e.employer_id = emp.id;

ALTER TABLE employees MODIFY employer_id BIGINT NOT NULL;

ALTER TABLE employees DROP INDEX uq_employees_employer_code;
ALTER TABLE employees DROP COLUMN employer_name;
ALTER TABLE employees
  ADD CONSTRAINT uq_employees_employer_code UNIQUE (employer_id, employee_code),
  ADD CONSTRAINT fk_employees_employer FOREIGN KEY (employer_id) REFERENCES employers(id);

CREATE INDEX idx_employers_payroll_day ON employers (payroll_day, active);
