"""Local voice inference. No credentials, cloud transcription or recording archive."""
from __future__ import annotations

import io
import os
import threading
from functools import lru_cache
from pathlib import Path
from typing import Literal

import numpy as np
from fastapi import APIRouter, File, Form, HTTPException, Response, UploadFile
from pydantic import BaseModel, Field

from . import marathi
from .synthesis import speak

router = APIRouter(prefix="/speech")
Language = Literal["en", "hi", "mr"]
MODEL = Path(os.getenv("WHISPER_MODEL_DIR", Path(__file__).resolve().parents[1] / ".cache/faster-whisper-small"))
MAX_BYTES = 2 * 1024 * 1024
RATE = 16000
MAX_SECONDS = 30
ENGLISH_FARM_TERMS = ("Farming crops wheat rice cotton tomato onion sugarcane vegetables "
                      "planting sowing harvest soil irrigation rain")
_slot = threading.Lock()


@lru_cache(maxsize=1)
def recognizer():
    # Load on first use so vision and on-device speech still work without a local model.
    if not all((MODEL / name).is_file() for name in ("model.bin", "config.json", "tokenizer.json")):
        raise HTTPException(503, "Local transcription model is not installed")
    from faster_whisper import WhisperModel
    return WhisperModel(str(MODEL), device="cpu", compute_type="int8", cpu_threads=4, local_files_only=True)


def decode(data: bytes) -> np.ndarray:
    # Limit decoded samples as well as file size. Never pass an uploaded path/URL to FFmpeg.
    if data[:4] == b"RIFF" and data[8:12] == b"WAVE":
        container = "wav"
    elif data[4:8] == b"ftyp":
        container = "mov"
    else:
        raise HTTPException(415, "Expected WAV or M4A audio")
    try:
        import av
    except (ImportError, OSError) as exc:
        raise HTTPException(503, "Audio decoder is unavailable") from exc
    samples = []
    count = 0
    try:
        with av.open(io.BytesIO(data), format=container, options={"protocol_whitelist": "pipe"}) as source:
            if len(source.streams) != 1 or len(source.streams.audio) != 1:
                raise HTTPException(415, "Expected one audio track")
            resampler = av.AudioResampler(format="fltp", layout="mono", rate=RATE)
            for frame in source.decode(audio=0):
                for mono in resampler.resample(frame):
                    count += mono.samples
                    if count > RATE * MAX_SECONDS:
                        raise HTTPException(413, "Audio exceeds 30 seconds")
                    samples.append(mono.to_ndarray().ravel())
    except (av.FFmpegError, ValueError, OverflowError) as exc:
        raise HTTPException(415, "Cannot read recording") from exc
    if count < RATE // 4:
        raise HTTPException(422, "No speech detected")
    audio = np.concatenate(samples)
    if not np.isfinite(audio).all() or np.max(np.abs(audio)) < 0.001:
        raise HTTPException(422, "No speech detected")
    return audio


@router.post("/transcribe")
def transcribe(language: Language = Form(...), audio: UploadFile = File(...)):
    if not _slot.acquire(blocking=False):
        raise HTTPException(503, "Local transcription is busy")
    try:
        data = audio.file.read(MAX_BYTES + 1)
        if len(data) > MAX_BYTES:
            raise HTTPException(413, "Recording too large")
        samples = decode(data)
        try:
            if language == "mr" and (marathi.MODEL / "tokenizer.json").is_file():
                text = marathi.transcribe(samples)
            else:
                segments, _ = recognizer().transcribe(
                    samples, language=language, task="transcribe", beam_size=3,
                    hotwords=ENGLISH_FARM_TERMS if language == "en" else None,
                    vad_filter=True, condition_on_previous_text=False, temperature=0,
                )
                text = " ".join(segment.text.strip() for segment in segments if segment.text.strip())
        except HTTPException:
            raise
        except Exception as exc:
            # Native runtimes expose different exception types. Keep errors and paths private.
            raise HTTPException(503, "Local transcription is unavailable") from exc
        if not text or len(text) > 2000:
            raise HTTPException(422, "Please record the question again")
        return {"text": text, "language": language}
    finally:
        _slot.release()


class SpeechRequest(BaseModel):
    language: Language
    text: str = Field(min_length=1, max_length=2000)


@router.post("/synthesize")
def synthesize(request: SpeechRequest):
    if not request.text.strip():
        raise HTTPException(422, "Text is required")
    try:
        wav = speak(request.text, request.language)
    except (RuntimeError, ImportError, OSError, AttributeError) as exc:
        raise HTTPException(503, "Local voice is unavailable") from exc
    return Response(wav, media_type="audio/wav", headers={"Cache-Control": "no-store"})
