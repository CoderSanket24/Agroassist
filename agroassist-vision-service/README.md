# Agroassist vision and speech service

This local FastAPI service runs the repository's two YOLO detection models and optional local speech engines. Spring Boot is the only client-facing entry point; the mobile app should upload images to Spring Boot, which forwards them here.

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

## Local speech

Install the dependencies above, then run this once in the service directory with the virtual environment active. It downloads the multilingual Faster Whisper Small model (about 485 MB) into an ignored directory.

```powershell
python -c "from huggingface_hub import snapshot_download; snapshot_download('Systran/faster-whisper-small', local_dir='.cache/faster-whisper-small', allow_patterns=['config.json','model.bin','vocabulary.txt','tokenizer.json','preprocessor_config.json'], token=False)"
```

For Marathi, also install the [Marathi-tuned Whisper Small ONNX weights](https://huggingface.co/onnx-community/whisper-small-marathi-ONNX) (about 475 MB). These improved transcription on the small local speech check. Download all three graphs before starting the service.

```powershell
python -c "from huggingface_hub import snapshot_download; snapshot_download('onnx-community/whisper-small-marathi-ONNX', revision='b14df72e79f19f70b6018ff2ca643a044c29f930', local_dir='.cache/whisper-small-marathi', allow_patterns=['onnx/encoder_model_quantized.onnx','onnx/decoder_model_quantized.onnx','onnx/decoder_with_past_model_quantized.onnx','tokenizer.json'], token=False)"
```

English and Hindi use Faster Whisper. Marathi prefers the dedicated model in `MARATHI_MODEL_DIR` (defaults to `.cache/whisper-small-marathi`). It uses the multilingual engine if the dedicated model is absent.

Set `WHISPER_MODEL_DIR` to use another local Faster Whisper multilingual directory. The service loads the model on the first transcription, uses CPU INT8 and never downloads weights during a request. eSpeak NG supplies basic local playback without a separate model download. Neither route requires a cloud API key. Keep FastAPI on loopback behind authenticated Spring Boot.

Run `python -m unittest discover -s tests` for validation and AAC decoding checks. For an optional smoke test with the installed model, run `python evaluate_speech.py` in a UTF-8 terminal. It compares four synthetic questions per language and times each transcription. English recognition includes a short farming vocabulary hint. See the [Phase 5 measurements](../evaluation/phase-5.md) for the results and limitations. This measures the combined synthesizer and recognizer on those clips only. To compare natural speech, run `python evaluate_speech.py --fleurs`. The optional check streams the first four eligible test recordings per language from [Google FLEURS](https://huggingface.co/datasets/google/fleurs) (CC BY 4.0). It measures word substitutions, deletions and insertions divided by reference words after simple punctuation and Unicode normalization. This small read-speech sample does not represent field conditions or code-mixed farming queries.

## Vision readiness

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
