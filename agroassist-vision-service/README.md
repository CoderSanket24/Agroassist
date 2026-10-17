# Agroassist disease-detection service

This local FastAPI service runs the repository's two YOLO detection models. Spring Boot is the only client-facing entry point; the mobile app should upload images to Spring Boot, which forwards them here.

## Local setup

Keep the model files at these paths. They are large runtime assets and are excluded from Git:

```text
agroassist-vision-service/yolo/model1.pt
agroassist-vision-service/yolo/model2.pt
```

From PowerShell:

```powershell
Set-Location .\agroassist-vision-service
py -3 -m venv venv
.\venv\Scripts\Activate.ps1
python -m pip install --upgrade pip
python -m pip install -r requirements.txt
python -m uvicorn main:app --host 127.0.0.1 --port 8000
```

The service loads both weights during startup. Startup fails with a clear error if either weight is missing or is not a YOLO detection model. Readiness is reported by `GET http://127.0.0.1:8000/health`:

```json
{"status":"ready","modelsLoaded":true}
```

Set `DISEASE_MIN_CONFIDENCE` to change the model's minimum detection score (default `0.25`). Spring Boot separately uses `DISEASE_ADVICE_MIN_CONFIDENCE` (default `0.55`) to decide whether a detection is confident enough to request knowledge-grounded management advice.

## Internal inference API

`POST /predict` accepts multipart fields `file` and `crop`. It accepts images up to 10 MB and 20 megapixels, decodes the image before inference, and returns the highest-confidence model result:

```powershell
curl.exe -X POST http://127.0.0.1:8000/predict `
  -F "crop=tomato" `
  -F "file=@C:\path\to\leaf.jpg"
```

The response status is `detected`, `healthy`, or `not_detected`. Detection labels and confidence come from the selected YOLO model. A `not_detected` response means the model did not return a detection above its configured threshold; it does not confirm that the plant is disease-free.

Supported crop hints:

- Model 1: apple, blueberry, cherry, corn, grape, orange, peach, pepper, potato, raspberry, soybean, squash, strawberry, tomato.
- Model 2: banana, cauliflower, chilli, groundnut, radish.

Aliases: `maize` maps to `corn`; `bell pepper` maps to `pepper`; `chili` maps to `chilli`. The service reports one highest-confidence detection per image. Use a clear, close photo of a single leaf for the intended screening workflow.

## Limits

- The service is configured for local development and binds to loopback by default.
- YOLO weights are local files; obtain and keep them in the exact paths above. Do not commit them.
- The model result is a screening signal, not a confirmed diagnosis. Verify symptoms in the field. Spring Boot withholds management advice for low-confidence detections and grounds available advice in the configured agricultural knowledge base.
- This service does not persist images or detection history.
