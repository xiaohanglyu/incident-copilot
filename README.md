# Incident Copilot

Incident Copilot helps on-call teams report incidents, track status changes,
and investigate with AI. Each incident has a timeline and a saved chat history.

## Prerequisites

- JDK 25 and Maven 3.9+
- Node.js 22.22+ with npm
- Docker with Compose

## Run it locally

Start each terminal in the repository root. The commands use the default ports.

**1. Configure the local environment.**

```bash
cp -n .env.example .env
```

In `.env`, replace the placeholders for `DB_PASSWORD`, `REDIS_PASSWORD`,
`OIDC_CLIENT_SECRET`, `KEYCLOAK_ADMIN_PASSWORD`, and `KEYCLOAK_TEST_USER_PASSWORD`.
Keep existing credentials if you already have a local environment. Exported
environment variables override `.env`.

Set `MCP_CREDENTIAL_ENCRYPTION_KEY` to the output of this command. Keep the key, because
stored MCP credentials cannot be read without it.

```bash
openssl rand -base64 32
```

For AI chat, set `MODEL_BASE_URL_LOCAL_LLAMA` to your llama.cpp server’s
`/v1` URL. You can start the app and manage incidents without a model server.

**2. Start the services and backend in terminal 1.**

```bash
docker compose up -d
docker compose ps
```

Wait for PostgreSQL and Redis to show `healthy`. The following command starts
Spring Boot once Keycloak is ready.

```bash
curl -fsS --retry 12 --retry-connrefused --retry-delay 2 http://localhost:8180/realms/incident-copilot/.well-known/openid-configuration >/dev/null &&
  cd backend && SPRING_PROFILES_ACTIVE=local mvn spring-boot:run
```

**3. Verify the backend and start the frontend in terminal 2.**

```bash
curl -fsS http://localhost:8080/actuator/health
```

When the response shows `"status":"UP"`, start the frontend.

```bash
cd frontend
npm ci
npm run dev
```

Open [localhost:5173](http://localhost:5173) and sign in as `alice` with
`KEYCLOAK_TEST_USER_PASSWORD` from `.env`. You should see Alice Chen on the home page.

**4. Stop the app.** Press Ctrl+C in both terminals. From the repository root,
run `docker compose down`. The PostgreSQL volume keeps your data.

## Documentation

| Topic | Guides |
|---|---|
| Product | [Product goals](docs/product.md) · [Glossary](docs/glossary.md) · [v1.0 specs](docs/specs/v1.0/overview.md) |
| Design | [Architecture](docs/architecture.md) · [Database](docs/database.md) |
| Configuration | [Environment variables](.env.example) · [Model providers](backend/src/main/resources/models.yml) · [OIDC providers](docs/specs/v1.0/002-002-configurable-oidc-provider.md) |
| Development | [Frontend](frontend/README.md) · [Testing](docs/testing.md) · [Postman API checks](postman/README.md) |
| Operations | [Deployment](docs/deployment.md) · [Troubleshooting](docs/deployment.md#troubleshooting) |

## License

[Apache License 2.0](LICENSE)
