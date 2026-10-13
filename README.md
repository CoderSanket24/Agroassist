# Agroassist

Agroassist is being rebuilt as a farmer-facing mobile application with a Spring Boot API, a FastAPI disease-detection service, PostgreSQL for application data, and MongoDB Atlas Vector Search for agricultural knowledge retrieval.

The older project in `D:\College\SY SEM-I\EDI` is a feature reference only. Its implementation and service architecture are not copied into this rebuild.

## Target services

| Component | Responsibility |
| --- | --- |
| React Native app | Farmer dashboard, advisory queries, voice interaction, weather, disease image upload, and profile |
| Spring Boot (`agroassist/`) | Public API, authentication, farmer data, advisory orchestration, weather integration, and calls to the vision service |
| FastAPI (`agroassist-vision-service/`) | YOLO image inference and structured disease results |
| PostgreSQL | Farmer accounts, profiles, and application activity/history |
| MongoDB Atlas Vector Search | Agricultural document chunks, embeddings, and source metadata for RAG |

See [the architecture](docs/architecture.md) and [API contracts](docs/api-contracts.md) for the initial design.

## Local setup

1. Copy `.env.example` to `.env` and set a local PostgreSQL password. Add provider credentials only when implementing those integrations.
2. Start PostgreSQL with `docker compose up -d postgres`.
3. Run the Spring Boot application from `agroassist/` with Java 21 and the Maven wrapper. Spring reads database settings from environment variables; set `POSTGRES_PASSWORD` and `DATABASE_URL` in the process environment when running it outside Docker.
4. Run the FastAPI vision service from `agroassist-vision-service/` with its Python dependencies and model weights available locally. Model weights are intentionally excluded from Git; see that service's setup notes once model distribution is finalized.

The React Native app and farmer-facing RAG retrieval/advisory endpoint will be added in later implementation parts.

## Agricultural knowledge ingestion

The initial ingestion utility is available under [`knowledge-base/`](knowledge-base/README.md). It converts approved PDF, Markdown, or text sources to chunks and embeddings, then upserts them with citation metadata to MongoDB Atlas. The farmer-facing retrieval and advisory endpoints are a later implementation part.

## Current implementation status

The repository has a Spring Boot API with PostgreSQL-backed farmer registration/login, BCrypt password hashing, signed bearer tokens, and a protected farmer profile endpoint. It also has a FastAPI YOLO prototype and a repeatable agricultural document ingestion pipeline for MongoDB Atlas Vector Search. The farmer-facing retrieval/advisory API, weather integration, the mobile app, and end-to-end feature flows are still being built.

For local runs, copy `.env.example` to `.env` for Docker Compose and set `JWT_SECRET` (at least 32 bytes) and the database variables in the environment used to start Spring Boot. Use a fresh local database for this rebuild; production schema changes will be managed through explicit migrations before deployment.
