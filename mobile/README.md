# Agroassist mobile app

The farmer client is an Expo React Native app. It includes registration/sign-in, secure token persistence, the farmer dashboard, profile editing, a multilingual RAG advisory screen with citations and spoken answers, on-device and optional local server voice input, a local weather screen with forecast-based farming tips, and a disease screening screen with photo upload and camera capture.

## Run locally

1. Install Node.js 22.13 or newer. Use an Android phone or an Android Studio emulator. Voice input needs an Agroassist development build. Expo Go lacks the native speech module.
2. From this directory, copy `.env.example` to `.env`.
3. For an Android emulator, keep `EXPO_PUBLIC_API_BASE_URL=http://10.0.2.2:8080`. For a physical phone, set it to the computer's LAN address, for example `http://192.168.1.20:8080`. The phone and computer must be on the same network.
4. Start PostgreSQL, Spring Boot, and the FastAPI vision service. Ensure both YOLO model weights are present and the backend can reach the vision service. Open the Spring Boot API port to the emulator or local network, and create an account through the app.
5. Run `npm ci`. Build a fresh development APK for the native audio recorder. A JavaScript reload cannot add it to an older APK. To build a new APK without Android Studio, run `npx eas-cli@latest build --platform android --profile development` and install the resulting APK. For a local Android Studio build, run `npm run android`.
6. Run `npm start` and open Agroassist on the phone. Scan the development server QR code if needed. Restart the server after changing the API address.

**Speak** asks the phone for offline recognition first. On Android this path requires Android 13 or newer and a compatible recognizer. Download a missing language pack if Android offers one. You can always type.

For unsupported languages, choose **Use local server for voice input** in **Ask**. Follow the [speech setup](../agroassist-vision-service/README.md#local-speech) first. Select the question language, start recording, then tap **Stop and transcribe**. Recording stops automatically after about 30 seconds and waits for **Transcribe**. **Cancel** discards the clip. The server only receives audio when you request transcription. Review the editable draft, especially crop names and numbers, before asking for advice.

**Read aloud** tries a matching phone voice for the answer language. If playback fails, **Read aloud using Agroassist server** sends the answer text to the local speech service. The phone's own text-to-speech engine controls its network use.

If microphone access was denied, use **Open app settings → Permissions → Microphone** and allow access while the app is in use. If Microphone is missing from the permission list, install a new development APK built with the current `app.json`. Restarting the JavaScript server alone cannot add a native permission. For local builds with an existing generated Android folder, run `npx expo prebuild --platform android` before rebuilding.

The backend and mobile app use plain HTTP for local development. Keep the API bound to a trusted local network. For a deployed build, use HTTPS and a release-specific configuration.

## Language checks

1. Select Marathi at sign-in for an English account. The dashboard should open in Marathi. Sign out and sign in without tapping a language to check persistence. An explicit selection, including English, updates the saved language on successful login.
2. In **Ask**, select **मराठी**, enter `खरीप भाताची nursery कधी पेरावी?` and set crop `भात`, season `खरीप`, district `रायगड`. Check the language of the answer and explanation and the original ICAR citation. Select **हिन्दी** and repeat with `धान की नर्सरी कब बोनी चाहिए?`. A language change here affects new questions and voice input. It leaves the saved profile unchanged.
3. Try **Speak**, check the transcript before submitting and play the answer with **Read aloud**. Open a Marathi answer from recent questions while Hindi is selected. Playback should use Marathi. Try a device missing a language pack, cancel a local recording and check the draft is unchanged. Repeat and transcribe. Verify switching tabs while recording discards the clip.
4. Check the translated crop picker and disease guidance. Crop IDs sent to the vision model stay unchanged. Source titles, excerpts, some provider descriptions, disease names and technical errors can remain in English.

## English MVP checks

Run `npm test` for the voice and Ask history tests. For the following device checks, configure the [backend services](../README.md#local-setup) and [index the agricultural documents](../knowledge-base/README.md).

- Register a test farmer, update the name and district in **Profile**, then verify both on **Home**. Sign out and sign back in. Check that the phone number is correct.
- In **Ask**, deny microphone access once and verify that typing still works. Grant access, dictate a question, review the text, and add a crop. For a source that covers rice brown spot, try “What are the symptoms of brown spot disease in rice?”
- With the current collection, clear the farm fields, choose Hindi and ask “गेहूँ की खेती कब शुरू करूँ?” If a general AI answer is available, verify that its warning appears and plays first, with no score or sources. Reopen it from **Recent questions** and check the label and playback again. A rejected answer should leave an evidence limitation. If wheat sources are added later, a cited answer may replace this example.
- Submit the question. Check the answer, retrieval score, explanation and citations. Try **Read aloud**, **Stop**, then replay to the end. Check that a question without supporting sources shows an evidence warning.
- Switch tabs and return to **Ask**, then reload the app. Open **Recent questions** and verify the saved date, question, explanation, sources and speech. **Use question** restores the question and context for editing without submitting it. Try another account, then return and use **Clear** to remove the saved history for this account.
- In **Weather**, test manual coordinates (for example, Pune at 18.52, 73.85) and current location. Verify the forecast and tips.
- In **Detect**, select a supported crop and a clear leaf photo. Check the screening result and its confidence separately from any cited advice. Repeat with the camera on a phone.
- Return to **Home** and check the counts and recent activity. Sign in with another farmer account to check that the histories stay separate.

## API integration

- `POST /api/v1/speech/transcribe` and `POST /api/v1/speech/synthesize`
- `POST /api/v1/auth/register` and `POST /api/v1/auth/login`
- `GET /api/v1/dashboard`
- `GET /api/v1/farmers/me` and `PATCH /api/v1/farmers/me`
- `POST /api/v1/advisories`
- `GET /api/v1/weather/forecast`
- `POST /api/v1/disease/detections`

Bearer tokens are stored with Expo SecureStore. The dashboard only displays counts and activity returned by the API; it does not substitute sample values when the API is unavailable. The advisory screen sends the original question and selected language and optional crop, growth-stage, season, and district context, then displays retrieval confidence and citations for grounded answers. For general AI responses it shows a warning before the answer, including in saved questions. Expo Speech reads the answer aloud on the device. The weather screen requests a local forecast with foreground location permission or manually entered coordinates and sends optional crop and growth-stage context to personalize farming tips. The disease screen accepts JPEG, PNG, or WebP photos up to 10 MB, requires one of the crops supported by the backend, and displays the screening result separately from any source-backed management advice.
