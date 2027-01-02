import io
import unittest
import wave
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

import av
import numpy as np
from fastapi import FastAPI
from fastapi.testclient import TestClient

from routers import speech


def sample(seconds=1, level=100):
    audio = io.BytesIO()
    with wave.open(audio, "wb") as wav:
        wav.setparams((1, 2, 16000, 0, "NONE", "not compressed"))
        wav.writeframes(np.full(16000 * seconds, level, dtype="<i2").tobytes())
    return audio.getvalue()


def aac():
    recording = io.BytesIO()
    with av.open(recording, mode="w", format="mp4") as output:
        stream = output.add_stream("aac", rate=44100)
        stream.layout = "mono"
        frame = av.AudioFrame.from_ndarray(
            np.sin(np.arange(44100) / 10).reshape((1, -1)).astype("float32"), format="fltp", layout="mono")
        frame.sample_rate = 44100
        for packet in stream.encode(frame):
            output.mux(packet)
        for packet in stream.encode():
            output.mux(packet)
    return recording.getvalue()


class SpeechTest(unittest.TestCase):
    def setUp(self):
        app = FastAPI()
        app.include_router(speech.router)
        self.client = TestClient(app)

    def transcribe(self, audio, lang="mr"):
        return self.client.post("/speech/transcribe", data={"language": lang},
                                files={"audio": ("ignored.m4a", audio, "audio/mp4")})

    @patch.object(speech.marathi, "MODEL", Path(__file__).parent)
    @patch.object(speech, "recognizer")
    def test_language_and_audio_are_passed_to_local_recognizer(self, recognizer):
        model = recognizer.return_value
        model.transcribe.return_value = ([SimpleNamespace(text=" भात "), SimpleNamespace(text=" कधी?")], None)
        for lang, audio in [("mr", aac()), ("hi", sample()), ("en", sample())]:
            result = self.transcribe(audio, lang)
            self.assertEqual({"text": "भात कधी?", "language": lang}, result.json())
            args, kwargs = model.transcribe.call_args
            self.assertEqual(kwargs["language"], lang)
            self.assertEqual(kwargs["task"], "transcribe")
            self.assertTrue(kwargs["vad_filter"])
            self.assertEqual(kwargs["hotwords"], speech.ENGLISH_FARM_TERMS if lang == "en" else None)
            # AAC includes up to two extra 1024-sample frames at 44.1 kHz.
            self.assertAlmostEqual(len(args[0]), 16000, delta=750 if lang == "mr" else 0)

    @patch.object(speech, "recognizer")
    def test_rejects_unsupported_oversized_or_empty_recordings_before_inference(self, recognizer):
        self.assertEqual(self.transcribe(sample(), "xx").status_code, 422)
        for data, status in [(b"hello", 415), (b"RIFF0000WAVE", 415), (sample(level=0), 422),
                             (sample(31), 413), (b"x" * (speech.MAX_BYTES + 1), 413)]:
            self.assertEqual(self.transcribe(data).status_code, status)
        recognizer.assert_not_called()

    @patch.object(speech.marathi, "MODEL")
    @patch.object(speech.marathi, "transcribe", return_value="भात कधी?")
    @patch.object(speech, "recognizer")
    def test_marathi_prefers_installed_local_model(self, recognizer, marathi, model):
        model.__truediv__.return_value.is_file.return_value = True
        response = self.transcribe(sample())
        self.assertEqual(response.json(), {"text": "भात कधी?", "language": "mr"})
        marathi.assert_called_once()
        recognizer.assert_not_called()

    @patch.object(speech.marathi, "MODEL", Path(__file__).parent)
    @patch.object(speech, "recognizer")
    def test_missing_or_busy_engine_and_no_transcript(self, recognizer):
        with speech._slot:
            self.assertEqual(self.transcribe(sample()).status_code, 503)
        recognizer.return_value.transcribe.return_value = ([], None)
        self.assertEqual(self.transcribe(sample()).status_code, 422)
        recognizer.side_effect = RuntimeError("private path")
        response = self.transcribe(sample())
        self.assertEqual(response.status_code, 503)
        self.assertNotIn("private path", response.text)

    @patch.object(speech, "speak")
    def test_playback_validation_and_no_store(self, speak):
        speak.return_value = sample()
        for lang, text in [("xx", "test"), ("en", " "), ("hi", "x" * 2001)]:
            response = self.client.post("/speech/synthesize", json={"language": lang, "text": text})
            self.assertEqual(response.status_code, 422)
        result = self.client.post("/speech/synthesize", json={"language": "mr", "text": "भात"})
        self.assertEqual(result.headers["content-type"], "audio/wav")
        self.assertEqual(result.headers["cache-control"], "no-store")
        self.assertEqual(result.content, speak.return_value)
        speak.assert_called_once_with("भात", "mr")
