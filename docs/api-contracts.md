# Initial API contracts

These contracts establish service boundaries for the rebuild. Registration, login, the authenticated farmer profile endpoints, the advisory endpoint, and disease detection are implemented against these shapes. Weather and dashboard endpoints remain planned and can gain fields as they are implemented, while keeping backward-compatible response shapes where possible.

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

Requires a bearer token. Send `multipart/form-data` with `image` (required, JPEG/PNG/WebP, up to 10 MB), `crop` (required), and optional `growthStage`, `season`, and `district`. The supported crop list is returned in the validation error for an unsupported crop. The service accepts `maize` as `corn`, `bell pepper` as `pepper`, and `chili` as `chilli`.

Spring Boot forwards the validated image to the local FastAPI YOLO service. Disease-management advice is generated in English by the existing RAG advisory flow only when the image prediction is confident enough. The detection is still returned when Atlas/Gemini advice is unavailable or the knowledge base lacks supporting evidence.

Example detected response (`200 OK`):

```json
{
  "detectionId": "uuid",
  "status": "detected",
  "crop": "tomato",
  "disease": {
    "classLabel": "Tomato___Early_blight",
    "name": "Early Blight",
    "confidence": 0.91,
    "healthy": false
  },
  "message": "The image is most consistent with Early Blight in tomato.",
  "adviceStatus": "available",
  "adviceMessage": "Review the cited passages and confirm the symptoms in the field before taking action.",
  "advice": {
    "advisoryId": "uuid",
    "answer": "...",
    "language": "en",
    "confidence": {
      "score": 0.82,
      "level": "high",
      "basis": "Mean Atlas similarity of the cited passages; this is a retrieval signal, not a calibrated probability."
    },
    "whyThisAdvice": "...",
    "citations": [],
    "needsMoreContext": false
  }
}
```

`status` is `detected`, `healthy`, or `not_detected`. Because Spring omits null JSON fields, `disease` and `advice` are absent for `not_detected`; for `healthy`, the healthy `disease` prediction is present and `advice` is absent. Both statuses use `adviceStatus: "not_applicable"`. If disease confidence is below `DISEASE_ADVICE_MIN_CONFIDENCE` (default `0.55`), the prediction is returned but advice is withheld (`adviceStatus: "low_confidence"`). If evidence is insufficient, `adviceStatus` is `insufficient_evidence`; if the RAG dependencies fail, it is `unavailable`.

Detection confidence describes the vision model prediction; it is distinct from advisory evidence confidence. The disease endpoint returns a per-request ID but does not persist detection history yet. The FastAPI service also exposes `GET /health` and internal `POST /predict`; mobile clients should call Spring Boot only.

## Dashboard

### `GET /api/v1/dashboard`

Returns the authenticated farmer's recent activity summaries and selected quick links/tips. The initial implementation should derive counts and history from persisted data, not hard-coded sample values.
