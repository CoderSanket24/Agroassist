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

1. Copy `.env.example` to `.env` in the repository root. Set `POSTGRES_PASSWORD`, `DATABASE_URL` and a random `JWT_SECRET` of at least 32 bytes. For advisories, set `MONGODB_ATLAS_URI` and `GROQ_API_KEY` or `GEMINI_API_KEY`. For weather forecasts, set `OPENWEATHER_API_KEY`.
2. Start PostgreSQL with `docker compose up -d postgres`.
3. From `agroassist/`, run `.\mvnw.cmd spring-boot:run` on Windows or `./mvnw spring-boot:run` on macOS/Linux with Java 21 or later. The application launcher loads the root `.env` as Java properties. Use unquoted `KEY=value` lines. Shell variables take precedence. Restart Spring Boot after changes.
4. Run the FastAPI vision service using [`agroassist-vision-service/README.md`](agroassist-vision-service/README.md). Its two YOLO model weights must be present locally; they are intentionally excluded from Git.

See the [mobile setup and language checks](mobile/README.md) to install the Android development build and exercise the farmer workflows.

## Choosing an advisory provider

Ask and disease guidance share the same Spring Boot settings. Keep API keys on the server. Switching providers requires no mobile rebuild or document re-ingestion.

| Setting | Behaviour |
| --- | --- |
| `LLM_PROVIDER=auto` (default) | Use Groq with `openai/gpt-oss-120b` if a Groq key is present, otherwise use Gemini. |
| `LLM_PROVIDER=groq` | Require the Groq key. Set `LLM_GEMINI_FALLBACK=false` as well to use Groq exclusively. |
| `LLM_PROVIDER=gemini` | Use only Gemini and require the Gemini key. |

With `LLM_GEMINI_FALLBACK=true` (default) and a Gemini key, the backend can send the same question, context and retrieved passages to Gemini once after a Groq connection failure, timeout, HTTP 408, 429 or 5xx. Disable fallback if those inputs must stay with Groq. Missing evidence, invalid credentials, refusals and invalid citations do not trigger fallback. Each provider has its own quota.

## Agricultural knowledge ingestion

The [knowledge base](knowledge-base/README.md) includes English summaries linked to pages in four agricultural publications and reviewed page maps for two locally supplied disease PDFs. The ingestion utility supports those summaries, PDF, Markdown and text sources. Existing installations can refresh PDF tags without replacing vectors. The Spring Boot advisory endpoint uses the same embedding model as ingestion, checks crop, season and district context, and asks the selected model for a cited answer.

## Multilingual advisories

Choose English, हिन्दी or मराठी under **Profile**. **Ask** can override the response and voice input language for one session. Marathi-English and Romanized Marathi questions keep their original wording. Local vocabulary, a selective search retry and translated public summaries work with the existing 384-dimensional index. No new API key, model download on the server or document ingestion is needed.

See the [retrieval results and evaluation steps](evaluation/multilingual.md) and [phone checks](mobile/README.md#language-checks). Speech availability depends on the phone. Hosted generation, Atlas and weather still have their existing quotas.

## English reliability evaluation

**Ask** looks for sources first. If none supports a low-risk farming question, the configured model can offer a short general answer. A warning in the selected language appears and plays before that answer. It has no citations or confidence score. Disease screening still requires sources for management guidance. Each model request uses the existing provider quota. A general answer can follow an unsuccessful evidence check and can be retried once if it is too long or includes numbers.

The [comparison guide](evaluation/README.md) explains how to compare the same model with and without retrieval. The [Phase 5 results](evaluation/phase-5.md) cover five language variants, district-specific retrieval and voice input. The benchmark keeps the general answer option off for its RAG comparison. The [Atlas retrieval checks](knowledge-base/README.md#checking-english-retrieval) test the wider collection separately.

## Current implementation status

The repository has a Spring Boot API with PostgreSQL-backed farmer registration/login, BCrypt password hashing, signed bearer tokens, a protected farmer profile endpoint, a protected RAG advisory endpoint, a protected disease-detection endpoint, a protected weather forecast endpoint, and a protected dashboard endpoint. Successful advisory, disease, and weather calls are recorded as compact per-farmer activity summaries for the dashboard; image bytes, coordinates, original questions, and generated answers are not retained in this activity log. The disease flow forwards leaf images to FastAPI YOLO, then requests cited multilingual management guidance from RAG when prediction confidence is sufficient. Weather forecasts use OpenWeatherMap and return English weather-based farming tips. The React Native app in [`mobile/`](mobile/) includes account registration/sign-in, secure token storage, the home dashboard, the multilingual RAG advisory screen with citations and spoken answers, a weather screen with forecast-based farming tips, a disease screen with leaf photo screening and cited advice, and profile editing; speech uses the phone first, with optional [local server transcription and playback](agroassist-vision-service/README.md#local-speech) for English, Hindi and Marathi.

The advisory route is `POST /api/v1/advisories`. It accepts a text question in English, Hindi, or Marathi, and optional crop, growth-stage, season, and district context. Cited answers include original sources, a retrieval score and a `whyThisAdvice` explanation. See the [response contract](docs/api-contracts.md) for `generalAi`, `sourceOnly` and `needsMoreContext`. Configure the Atlas Vector Search index and ingest approved documents before using it.
