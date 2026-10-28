# Agroassist mobile app

The farmer client is an Expo React Native app. It includes registration/sign-in, secure token persistence, the farmer dashboard, profile editing, an English RAG advisory screen with citations and spoken answers, on-device English voice input, a local weather screen with forecast-based farming tips, and a disease screening screen with photo upload and camera capture.

## Run locally

1. Install Node.js 22.13 or newer and Android Studio with an Android emulator, or connect an Android phone with USB debugging enabled. Voice input uses native code, so use the development build instead of Expo Go.
2. From this directory, copy `.env.example` to `.env`.
3. For an Android emulator, keep `EXPO_PUBLIC_API_BASE_URL=http://10.0.2.2:8080`. For a physical phone, set it to the computer's LAN address, for example `http://192.168.1.20:8080`. The phone and computer must be on the same network.
4. Start PostgreSQL, Spring Boot, and the FastAPI vision service. Ensure both YOLO model weights are present and the backend can reach the vision service. Open the Spring Boot API port to the emulator or local network, and create an account through the app.
5. Run `npm install`, then `npm run android` to build and install the native development app. For later sessions run `npm start` and open the installed Agroassist development app. On macOS, `npm run ios` builds for the iOS simulator.

Voice transcription requires on-device English speech recognition. Android may need the English offline speech model downloaded through the in-app action; devices without on-device recognition can still use typed questions. The microphone is used only while recording a question, and audio is not sent to Agroassist.

The backend and mobile app use plain HTTP for local development. Keep the API bound to a trusted local network. For a deployed build, use HTTPS and a release-specific configuration.

## API integration

- `POST /api/v1/auth/register` and `POST /api/v1/auth/login`
- `GET /api/v1/dashboard`
- `GET /api/v1/farmers/me` and `PATCH /api/v1/farmers/me`
- `POST /api/v1/advisories`
- `GET /api/v1/weather/forecast`
- `POST /api/v1/disease/detections`

Bearer tokens are stored with Expo SecureStore. The dashboard only displays counts and activity returned by the API; it does not substitute sample values when the API is unavailable. The advisory screen sends English questions and optional crop, growth-stage, season, and district context, then displays retrieval confidence, the explanation, and citations. Expo Speech reads the answer aloud on the device. The weather screen requests a local forecast with foreground location permission or manually entered coordinates and sends optional crop and growth-stage context to personalize farming tips. The disease screen accepts JPEG, PNG, or WebP photos up to 10 MB, requires one of the crops supported by the backend, and displays the screening result separately from any source-backed management advice.
