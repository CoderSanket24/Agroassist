from __future__ import annotations

import io
import logging
import os
import re
import threading
from pathlib import Path
from typing import Literal

from PIL import Image
from fastapi import APIRouter, File, Form, HTTPException, UploadFile
from pydantic import BaseModel, Field
from starlette.concurrency import run_in_threadpool
from ultralytics import YOLO


logger = logging.getLogger(__name__)
router = APIRouter()

SERVICE_DIR = Path(__file__).resolve().parents[1]
MODEL1_PATH = SERVICE_DIR / "yolo" / "model1.pt"
MODEL2_PATH = SERVICE_DIR / "yolo" / "model2.pt"
MAX_IMAGE_BYTES = 10 * 1024 * 1024
MAX_IMAGE_PIXELS = 20_000_000
ALLOWED_IMAGE_FORMATS = {"JPEG", "PNG", "WEBP"}

MODEL1_CROPS = {
    "apple", "blueberry", "cherry", "corn", "grape", "orange", "peach", "pepper",
    "potato", "raspberry", "soybean", "squash", "strawberry", "tomato",
}
MODEL2_CROPS = {"banana", "cauliflower", "chilli", "groundnut", "radish"}
CROP_ALIASES = {
    "maize": "corn",
    "bell pepper": "pepper",
    "chili": "chilli",
}
CROP_MODEL_PATHS = {
    **{crop: MODEL1_PATH for crop in MODEL1_CROPS},
    **{crop: MODEL2_PATH for crop in MODEL2_CROPS},
}

try:
    MIN_CONFIDENCE = float(os.getenv("DISEASE_MIN_CONFIDENCE", "0.25"))
except ValueError as error:
    raise RuntimeError("DISEASE_MIN_CONFIDENCE must be a number between 0 and 1") from error
if not 0.0 < MIN_CONFIDENCE < 1.0:
    raise RuntimeError("DISEASE_MIN_CONFIDENCE must be greater than 0 and less than 1")

_models: dict[Path, YOLO] = {}
_model_lock = threading.Lock()
_inference_locks = {MODEL1_PATH: threading.Lock(), MODEL2_PATH: threading.Lock()}


class Prediction(BaseModel):
    classLabel: str
    name: str
    confidence: float = Field(ge=0.0, le=1.0)
    healthy: bool


class PredictionResponse(BaseModel):
    status: Literal["detected", "healthy", "not_detected"]
    crop: str
    prediction: Prediction | None
    message: str


def normalize_crop(value: str) -> str:
    crop = re.sub(r"\s+", " ", value.strip().lower().replace("_", " "))
    return CROP_ALIASES.get(crop, crop)


def load_models() -> None:
    """Load each local model once when the service starts."""
    with _model_lock:
        if len(_models) == 2:
            return

        loaded: dict[Path, YOLO] = {}
        for model_path in (MODEL1_PATH, MODEL2_PATH):
            if not model_path.is_file():
                raise FileNotFoundError(
                    f"Required YOLO weights are missing: {model_path}. "
                    "Place the local model files in agroassist-vision-service/yolo/."
                )
            model = YOLO(model_path)
            if getattr(model, "task", "detect") != "detect":
                raise RuntimeError(f"Expected a YOLO detection model at {model_path.name}")
            loaded[model_path] = model

        _models.clear()
        _models.update(loaded)


def clear_models() -> None:
    with _model_lock:
        _models.clear()


def models_ready() -> bool:
    with _model_lock:
        return len(_models) == 2


def _model_for(crop: str) -> tuple[Path, YOLO]:
    model_path = CROP_MODEL_PATHS[crop]
    if model_path in _models:
        return model_path, _models[model_path]

    # The app lifespan normally fills this registry before accepting requests.
    # Loading on demand also keeps direct local calls simple.
    with _model_lock:
        if model_path in _models:
            return model_path, _models[model_path]
        if not _models:
            if not model_path.is_file():
                raise HTTPException(status_code=503, detail="The disease model weights are unavailable")
            return model_path, YOLO(model_path)
        raise HTTPException(status_code=503, detail="The disease models are not fully initialized")


def _display_disease_name(class_label: str, crop: str) -> str:
    label = class_label.split("___", maxsplit=1)[-1]
    prefixes = {
        "pepper": "pepper_bell_",
        "chilli": "chilli_",
        "cauliflower": "cauliflower_",
        "groundnut": "groundnut_",
        "banana": "banana_",
        "radish": "radish_",
    }
    prefix = prefixes.get(crop, f"{crop}_")
    if label.lower().startswith(prefix):
        label = label[len(prefix):]
    return re.sub(r"\s+", " ", label.replace("_", " ").strip()).title()


def _infer(image: Image.Image, crop: str) -> tuple[str, float] | None:
    model_path, model = _model_for(crop)
    with _inference_locks[model_path]:
        if hasattr(model, "predict"):
            results = model.predict(source=image, conf=MIN_CONFIDENCE, verbose=False)
        else:
            results = model(image)

    if not results or results[0].boxes is None or len(results[0].boxes) == 0:
        return None

    boxes = results[0].boxes
    confidences = boxes.conf.tolist()
    classes = boxes.cls.tolist()
    best = max(range(len(confidences)), key=confidences.__getitem__)
    class_index = int(classes[best])
    names = model.names
    class_label = names[class_index] if isinstance(names, dict) else names[class_index]
    return str(class_label), float(confidences[best])


@router.post("/predict", response_model=PredictionResponse)
async def predict_disease(file: UploadFile = File(...), crop: str = Form(...)) -> dict[str, object]:
    normalized_crop = normalize_crop(crop)
    if not normalized_crop:
        raise HTTPException(status_code=422, detail="Crop is required")
    if normalized_crop not in CROP_MODEL_PATHS:
        supported = ", ".join(sorted(CROP_MODEL_PATHS))
        raise HTTPException(status_code=422, detail=f"Unsupported crop. Supported crops: {supported}")

    contents = await file.read(MAX_IMAGE_BYTES + 1)
    if not contents:
        raise HTTPException(status_code=400, detail="The uploaded image is empty")
    if len(contents) > MAX_IMAGE_BYTES:
        raise HTTPException(status_code=413, detail="Image must be 10 MB or smaller")

    source = None
    try:
        source = Image.open(io.BytesIO(contents))
        if getattr(source, "format", None) not in ALLOWED_IMAGE_FORMATS:
            raise HTTPException(status_code=415, detail="Upload a JPEG, PNG, or WebP image")
        width, height = getattr(source, "size", (1, 1))
        if width * height > MAX_IMAGE_PIXELS:
            raise HTTPException(status_code=413, detail="Image dimensions are too large")
        image = source.convert("RGB")
    except HTTPException:
        raise
    except (OSError, ValueError, TypeError) as error:
        raise HTTPException(status_code=400, detail="Upload a valid JPEG, PNG, or WebP image") from error
    finally:
        close = getattr(source, "close", None)
        if close is not None:
            close()

    try:
        result = await run_in_threadpool(_infer, image, normalized_crop)
    except HTTPException:
        raise
    except Exception as error:
        logger.exception("YOLO inference failed for crop %s", normalized_crop)
        raise HTTPException(status_code=503, detail="Disease detection is temporarily unavailable") from error
    finally:
        close = getattr(image, "close", None)
        if close is not None:
            close()

    if result is None:
        return {
            "status": "not_detected",
            "crop": normalized_crop,
            "prediction": None,
            "message": ("No disease was detected with enough confidence. Retake a clear photo of one leaf "
                        "in good light and try again."),
        }

    class_label, confidence = result
    healthy = class_label.lower().endswith("healthy")
    name = "Healthy" if healthy else _display_disease_name(class_label, normalized_crop)
    status = "healthy" if healthy else "detected"
    message = (
        f"The image is most consistent with a healthy {normalized_crop} leaf."
        if healthy
        else f"The image is most consistent with {name} in {normalized_crop}."
    )
    return {
        "status": status,
        "crop": normalized_crop,
        "prediction": Prediction(
            classLabel=class_label,
            name=name,
            confidence=confidence,
            healthy=healthy,
        ).model_dump(),
        "message": message,
    }
