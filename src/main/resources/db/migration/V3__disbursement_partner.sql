ALTER TABLE advance_requests
  MODIFY COLUMN status ENUM(
    'REQUESTED','APPROVED','REJECTED','DISBURSED','REPAID',
    'DISBURSEMENT_PENDING','DISBURSEMENT_FAILED'
  ) NOT NULL;

ALTER TABLE advance_status_history
  MODIFY COLUMN from_status ENUM(
    'REQUESTED','APPROVED','REJECTED','DISBURSED','REPAID',
    'DISBURSEMENT_PENDING','DISBURSEMENT_FAILED'
  ) NULL;

ALTER TABLE advance_status_history
  MODIFY COLUMN to_status ENUM(
    'REQUESTED','APPROVED','REJECTED','DISBURSED','REPAID',
    'DISBURSEMENT_PENDING','DISBURSEMENT_FAILED'
  ) NOT NULL;

CREATE TABLE disbursement_attempts (
  id                BIGINT AUTO_INCREMENT PRIMARY KEY,
  advance_id        BIGINT NOT NULL,
  attempt_no        INT NOT NULL,
  partner_reference VARCHAR(64) NOT NULL,
  outcome           ENUM('PENDING','SUCCESS','FAILURE','TIMEOUT') NOT NULL,
  created_at        DATETIME(6) NOT NULL,
  CONSTRAINT uq_disbursement_partner_ref UNIQUE (partner_reference),
  CONSTRAINT uq_disbursement_advance_attempt UNIQUE (advance_id, attempt_no),
  CONSTRAINT fk_disbursement_advance FOREIGN KEY (advance_id) REFERENCES advance_requests(id),
  INDEX idx_disbursement_advance (advance_id)
);
