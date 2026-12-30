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

1. Copy `.env.example` to `.env` and set a local PostgreSQL password. To use advisories, configure `MONGODB_ATLAS_URI` and `GEMINI_API_KEY`. To use weather forecasts, configure `OPENWEATHER_API_KEY`.
2. Start PostgreSQL with `docker compose up -d postgres`.
3. Run the Spring Boot application from `agroassist/` with Java 21 and the Maven wrapper. Spring reads settings from environment variables; set `POSTGRES_PASSWORD`, `DATABASE_URL`, and `JWT_SECRET` in the process environment when running it outside Docker. Configure `MONGODB_ATLAS_URI` and `GEMINI_API_KEY` for advisories, and `OPENWEATHER_API_KEY` for forecasts.
4. Run the FastAPI vision service using [`agroassist-vision-service/README.md`](agroassist-vision-service/README.md). Its two YOLO model weights must be present locally; they are intentionally excluded from Git.

See the [mobile setup and English MVP checks](mobile/README.md) to install the Android development build and exercise the farmer workflows.

## Agricultural knowledge ingestion

The [knowledge base](knowledge-base/README.md) includes English summaries linked to pages in four agricultural publications and reviewed page maps for two locally supplied disease PDFs. The ingestion utility supports those summaries, PDF, Markdown and text sources. Existing installations can refresh PDF tags without replacing vectors. The Spring Boot advisory endpoint uses the same embedding model as ingestion, checks crop, season and district context, and asks Gemini for a cited answer.

## English reliability evaluation

The [comparison guide](evaluation/README.md) explains how to run the ten English questions with and without retrieval, review the answers, and reproduce the metrics. This optional benchmark uses only the four sets of public summaries. The [Atlas retrieval checks](knowledge-base/README.md#checking-english-retrieval) test the wider collection separately. The farmer app continues to use the grounded advisory endpoint.

## Current implementation status

The repository has a Spring Boot API with PostgreSQL-backed farmer registration/login, BCrypt password hashing, signed bearer tokens, a protected farmer profile endpoint, a protected RAG advisory endpoint, a protected disease-detection endpoint, a protected weather forecast endpoint, and a protected dashboard endpoint. Successful advisory, disease, and weather calls are recorded as compact per-farmer activity summaries for the dashboard; image bytes, coordinates, original questions, and generated answers are not retained in this activity log. The disease flow forwards leaf images to FastAPI YOLO, then requests cited English management guidance from RAG when prediction confidence is sufficient. Weather forecasts use OpenWeatherMap and return English weather-based farming tips. The React Native app in [`mobile/`](mobile/) includes account registration/sign-in, secure token storage, the home dashboard, the English RAG advisory screen with citations and spoken answers, a weather screen with forecast-based farming tips, a disease screen with leaf photo screening and cited advice, and profile editing; on-device English voice input is available.

The advisory route is `POST /api/v1/advisories`. It accepts a text question in English, Hindi, or Marathi, and optional crop, growth-stage, season, and district context. The response contains retrieved-source citations, an Atlas retrieval confidence signal, a `whyThisAdvice` explanation, and `needsMoreContext` when evidence is insufficient. Configure the Atlas Vector Search index and ingest approved documents before using it; set `MONGODB_ATLAS_URI` and `GEMINI_API_KEY` in the local environment.

For local runs, copy `.env.example` to `.env` for Docker Compose and set `JWT_SECRET` (at least 32 bytes) and the database variables in the environment used to start Spring Boot. Use a fresh local database for this rebuild; production schema changes will be managed through explicit migrations before deployment.
