-- V6: Remove the insecure seeded default administrator account.
-- The V3 seed used the well-known password "admin123"; keep the startup check
-- (DefaultAdminCredentialStartupCheck) effective by ensuring no account retains it.
DELETE FROM users
WHERE email = 'admin@tatkal.com'
  AND role = 'ADMIN'
  AND password = '$2a$10$GO8UFwb90u18ZcyxHYkoK.mlLMkzV6EziuUuoaKHBVUkDCZUFQYlK';