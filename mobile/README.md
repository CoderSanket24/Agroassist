# Agroassist mobile app

The farmer client is an Expo React Native app. This first mobile slice includes registration/sign-in, secure token persistence, the farmer dashboard, and profile editing. It uses the Spring Boot API; the remaining advisory, weather, and disease screens will be added in the next implementation parts.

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

Bearer tokens are stored with Expo SecureStore. The dashboard only displays counts and activity returned by the API; it does not substitute sample values when the API is unavailable.
