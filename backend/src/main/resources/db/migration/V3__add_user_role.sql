-- V3: Add RBAC role to users
ALTER TABLE users ADD COLUMN role VARCHAR(20) NOT NULL DEFAULT 'USER';
UPDATE users SET role = 'USER' WHERE role IS NULL;

-- Seed an admin account (password: admin123)
INSERT INTO users (name, email, phone, password, role)
VALUES ('Admin', 'admin@tatkal.com', '9999999999',
        '$2a$10$GO8UFwb90u18ZcyxHYkoK.mlLMkzV6EziuUuoaKHBVUkDCZUFQYlK', 'ADMIN')
ON CONFLICT (email) DO UPDATE SET role = 'ADMIN';