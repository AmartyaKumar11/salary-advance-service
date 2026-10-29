CREATE TABLE users (
  id            BIGINT AUTO_INCREMENT PRIMARY KEY,
  email         VARCHAR(255) NOT NULL,
  password_hash VARCHAR(100) NOT NULL,
  role          ENUM('EMPLOYEE','ADMIN') NOT NULL,
  created_at    DATETIME(6) NOT NULL,
  CONSTRAINT uq_users_email UNIQUE (email)
);

CREATE TABLE employees (
  id             BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id        BIGINT NOT NULL,
  employer_name  VARCHAR(120) NOT NULL,
  employee_code  VARCHAR(40)  NOT NULL,
  full_name      VARCHAR(120) NOT NULL,
  monthly_salary DECIMAL(12,2) NOT NULL,
  active         BOOLEAN NOT NULL DEFAULT TRUE,
  created_at     DATETIME(6) NOT NULL,
  CONSTRAINT uq_employees_user UNIQUE (user_id),
  CONSTRAINT uq_employees_employer_code UNIQUE (employer_name, employee_code),
  CONSTRAINT fk_employees_user FOREIGN KEY (user_id) REFERENCES users(id),
  CONSTRAINT ck_employees_salary CHECK (monthly_salary > 0)
);

CREATE TABLE advance_requests (
  id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
  employee_id         BIGINT NOT NULL,
  amount              DECIMAL(12,2) NOT NULL,
  status              ENUM('REQUESTED','APPROVED','REJECTED','DISBURSED','REPAID') NOT NULL,
  reason              VARCHAR(255) NULL,
  idempotency_key     VARCHAR(64) NOT NULL,
  request_fingerprint CHAR(64) NOT NULL,
  version             BIGINT NOT NULL DEFAULT 0,
  requested_at        DATETIME(6) NOT NULL,
  updated_at          DATETIME(6) NOT NULL,
  CONSTRAINT uq_advance_employee_key UNIQUE (employee_id, idempotency_key),
  CONSTRAINT fk_advance_employee FOREIGN KEY (employee_id) REFERENCES employees(id),
  CONSTRAINT ck_advance_amount CHECK (amount > 0),
  INDEX idx_advance_employee_status (employee_id, status),
  INDEX idx_advance_status_requested (status, requested_at)
);

CREATE TABLE advance_status_history (
  id                 BIGINT AUTO_INCREMENT PRIMARY KEY,
  advance_id         BIGINT NOT NULL,
  from_status        ENUM('REQUESTED','APPROVED','REJECTED','DISBURSED','REPAID') NULL,
  to_status          ENUM('REQUESTED','APPROVED','REJECTED','DISBURSED','REPAID') NOT NULL,
  changed_by_user_id BIGINT NOT NULL,
  changed_at         DATETIME(6) NOT NULL,
  CONSTRAINT fk_hist_advance FOREIGN KEY (advance_id) REFERENCES advance_requests(id),
  CONSTRAINT fk_hist_user FOREIGN KEY (changed_by_user_id) REFERENCES users(id),
  INDEX idx_hist_advance (advance_id)
);
