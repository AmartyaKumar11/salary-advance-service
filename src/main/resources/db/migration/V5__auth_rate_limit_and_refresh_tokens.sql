-- Unresolved login attempts per (normalized username, client IP). A row is written BEFORE the password is
-- checked and deleted on success, so concurrent guesses cannot all slip past the limit.
CREATE TABLE login_attempts (
  id           BIGINT AUTO_INCREMENT PRIMARY KEY,
  username     VARCHAR(255) NOT NULL,
  client_ip    VARCHAR(45)  NOT NULL,
  attempted_at DATETIME(6)  NOT NULL
);
CREATE INDEX idx_login_attempts_key ON login_attempts (username, client_ip, attempted_at);
CREATE INDEX idx_login_attempts_at ON login_attempts (attempted_at);

-- Fixed-window request counter per client IP for /api/auth/**.
CREATE TABLE auth_ip_hits (
  id           BIGINT AUTO_INCREMENT PRIMARY KEY,
  client_ip    VARCHAR(45) NOT NULL,
  window_start DATETIME(6) NOT NULL,
  hits         INT         NOT NULL,
  CONSTRAINT uq_auth_ip_hits_window UNIQUE (client_ip, window_start)
);

-- Only the SHA-256 (hex) of the opaque refresh token is stored. A family is one login session.
CREATE TABLE refresh_tokens (
  id             BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id        BIGINT      NOT NULL,
  token_hash     VARCHAR(64) NOT NULL,
  family_id      VARCHAR(36) NOT NULL,
  expires_at     DATETIME(6) NOT NULL,
  revoked_at     DATETIME(6) NULL,
  replaced_by_id BIGINT      NULL,
  created_at     DATETIME(6) NOT NULL,
  CONSTRAINT uq_refresh_tokens_hash UNIQUE (token_hash),
  CONSTRAINT fk_refresh_tokens_user FOREIGN KEY (user_id) REFERENCES users(id),
  -- SET NULL so the cleanup job can delete a chain in any order without tripping the self-reference.
  CONSTRAINT fk_refresh_tokens_replaced FOREIGN KEY (replaced_by_id) REFERENCES refresh_tokens(id) ON DELETE SET NULL
);
CREATE INDEX idx_refresh_tokens_family ON refresh_tokens (family_id);
CREATE INDEX idx_refresh_tokens_expires ON refresh_tokens (expires_at);
