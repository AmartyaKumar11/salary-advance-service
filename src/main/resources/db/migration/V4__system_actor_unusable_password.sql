-- V2 seeded the system actor with the widely published BCrypt hash of "password", so anyone could log in as it.
-- Replace it with the hash of a random 64-character secret that was generated once and discarded: no one can log in.
UPDATE users
SET password_hash = '$2a$10$GEFoOw0op6mi.sUmnuAYQ.MjTHQwh2vVwxOLWIBM8jTkoMm27/Jke'
WHERE email = 'system@salary-advance.local';
