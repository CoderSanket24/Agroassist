# Initial API contracts

These contracts establish service boundaries for the rebuild. Registration, login, the authenticated farmer profile endpoints, and the advisory endpoint are implemented against these shapes. Remaining feature endpoints are planned and can gain fields as they are implemented, while keeping backward-compatible response shapes where possible.

## Shared conventions

- Public base path: `/api/v1`
- JSON uses camelCase field names and UUID strings for identifiers.
- Error responses use Spring's standard problem response shape with a stable error code and human-readable message.
- Authenticated routes use `Authorization: Bearer <token>`.
- The mobile client calls Spring Boot. FastAPI endpoints are internal and may use a different path.

## Authentication and profile

### `POST /api/v1/auth/register`

Request:

```json
{
  "name": "Farmer name",
  "phone": "+919876543210",
  "password": "user supplied password",
  "district": "Nashik",
  "preferredLanguage": "mr"
}
```

Response (`201 Created`):

```json
{
  "farmerId": "uuid",
  "name": "Farmer name",
  "accessToken": "token",
  "tokenType": "Bearer"
}
```

### `POST /api/v1/auth/login`

Accepts phone and password; returns the same token/user shape as registration. Passwords are never returned.

### `GET /api/v1/farmers/me` and `PATCH /api/v1/farmers/me`

Read or update the authenticated farmer's name, district, preferred language, and optional farming context (such as crops grown). Never use a client-supplied farmer ID to authorize access to a profile.

## Advisory

### `POST /api/v1/advisories`

Requires a bearer token. The `language` field is optional and defaults to `en`. The server uses the same multilingual embedding model as the ingestion utility, then retrieves up to the configured `RAG_TOP_K` chunks from the configured Atlas Vector Search index. Crop context is also used as a retrieval filter when provided; growth stage, season, and district are passed to answer generation as context.

The route returns an abstention with no citations and `needsMoreContext: true` when no retrieved chunk meets the configured relevance threshold. Generated citations are restricted to retrieved chunk IDs. The confidence score is the mean Atlas similarity of cited passages and is a retrieval signal, not a calibrated probability.

Request:

```json
{
  "question": "My tomato leaves have spots. What should I check?",
  "language": "en",
  "context": {
    "crop": "tomato",
    "growthStage": "flowering",
    "season": "kharif",
    "district": "Nashik"
  }
}
```

Response (`200 OK`):

```json
{
  "advisoryId": "uuid",
  "answer": "...",
  "language": "en",
  "confidence": {
    "score": 0.82,
    "level": "high",
    "basis": "Mean Atlas similarity of the cited passages; this is a retrieval signal, not a calibrated probability."
  },
  "whyThisAdvice": "...",
  "citations": [
    {
      "sourceId": "source-id",
      "title": "Document title",
      "organization": "ICAR",
      "url": "https://example.org/document",
      "page": 12,
      "excerpt": "Relevant supporting passage"
    }
  ],
  "needsMoreContext": false
}
```

Voice queries use speech-to-text to produce the same `question` input and then follow this exact advisory flow. Response audio is a client-side text-to-speech capability unless a later requirement calls for generated audio from a service.

## Weather

### `GET /api/v1/weather/forecast?latitude=...&longitude=...&language=mr&crop=tomato&growthStage=flowering`

Returns current conditions, forecast periods, and localized farming tips. Spring Boot retrieves weather-provider data; API credentials stay server-side. Weather-derived tips must be labeled separately from document citations unless they are also grounded in retrieved sources.

## Disease detection

### `POST /api/v1/disease/detections`

`multipart/form-data` fields: `image` (required), `crop` (optional hint), and `language` (optional; defaults to farmer preference).

Spring Boot forwards the validated upload to FastAPI. Example response:

```json
{
  "detectionId": "uuid",
  "crop": "tomato",
  "disease": {
    "name": "Early blight",
    "confidence": 0.91
  },
  "advice": {
    "summary": "...",
    "treatment": "...",
    "prevention": "...",
    "citations": []
  }
}
```

Detection confidence describes the vision model prediction; it is distinct from advisory evidence confidence.

## Dashboard

### `GET /api/v1/dashboard`

Returns the authenticated farmer's recent activity summaries and selected quick links/tips. The initial implementation should derive counts and history from persisted data, not hard-coded sample values.
