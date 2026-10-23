# Agroassist mobile app

The farmer client is an Expo React Native app. It includes registration/sign-in, secure token persistence, the farmer dashboard, profile editing, an English RAG advisory screen with citations and spoken answers, and a local weather screen with forecast-based farming tips. Disease image upload and voice capture remain for later mobile parts.

## Run locally

1. Install Node.js 22.13 or newer and Android Studio with an Android emulator, or use an Android phone with Expo Go.
2. From this directory, copy `.env.example` to `.env`.
3. For an Android emulator, keep `EXPO_PUBLIC_API_BASE_URL=http://10.0.2.2:8080`. For a physical phone, set it to the computer's LAN address, for example `http://192.168.1.20:8080`. The phone and computer must be on the same network.
4. Start PostgreSQL and the Spring Boot API. Open the backend port to the emulator or local network, and create an account through the app.
5. Run `npm install`, then `npm start`. Press `a` to open the Android emulator or scan the Expo QR code with Expo Go.

The backend and mobile app use plain HTTP for local development. Keep the API bound to a trusted local network. For a deployed build, use HTTPS and a release-specific configuration.

## API integration

- `POST /api/v1/auth/register` and `POST /api/v1/auth/login`
- `GET /api/v1/dashboard`
- `GET /api/v1/farmers/me` and `PATCH /api/v1/farmers/me`
- `POST /api/v1/advisories`
- `GET /api/v1/weather/forecast`

Bearer tokens are stored with Expo SecureStore. The dashboard only displays counts and activity returned by the API; it does not substitute sample values when the API is unavailable. The advisory screen sends English questions and optional crop, growth-stage, season, and district context, then displays retrieval confidence, the explanation, and citations. Expo Speech reads the answer aloud on the device. The weather screen requests a local forecast with foreground location permission or manually entered coordinates and sends optional crop and growth-stage context to personalize farming tips.
