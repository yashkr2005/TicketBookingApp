# Security Policy

## Supported Versions

| Version | Supported          |
| ------- | ------------------ |
| main    | :white_check_mark: |

## Reporting a Vulnerability

Please disclose security vulnerabilities responsibly. Do **not** create public
issues for security bugs. Contact the maintainer directly.

## Secrets Management

- No secrets, passwords, or cryptographic keys are stored in this repository.
- All sensitive configuration is injected via environment variables.
- See `.env.example` for the full list of required environment variables.
- Never commit `.env`, `*.pem`, `*.key`, `id_*`, or cloud credential files.
- `.env`, `.env.*` (except `.env.example`) and build artifacts are gitignored.
- Rotate any credential that may have been accidentally committed.

## Local Development

1. Copy `.env.example` to `.env`.
2. Fill in development values.
3. Start infrastructure: `docker-compose up -d`.

## Production

Provide all production values via your platform's secret store
(AWS Secrets Manager, ECS task environment, GitHub Actions secrets, etc.).
The `application-prod.yml` profile is fully env-var driven.
