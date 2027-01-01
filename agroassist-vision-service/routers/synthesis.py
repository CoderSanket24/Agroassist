"""In-memory offline eSpeak NG synthesis. The engine's voice and callback are process-global."""
import ctypes as c
import io
import os
import threading
import wave
from functools import lru_cache

_lock = threading.Lock()
_callback = c.CFUNCTYPE(c.c_int, c.c_void_p, c.c_int, c.c_void_p)
_MAX_PCM = 8 * 1024 * 1024


@lru_cache(maxsize=1)
def _engine():
    from espeakng_loader import get_data_path, load_library

    engine = load_library()
    if engine is None:
        raise RuntimeError("Speech engine unavailable")
    engine.espeak_Initialize.argtypes = [c.c_int, c.c_int, c.c_char_p, c.c_int]
    engine.espeak_SetSynthCallback.argtypes = [_callback]
    engine.espeak_SetSynthCallback.restype = None
    engine.espeak_SetVoiceByName.argtypes = [c.c_char_p]
    engine.espeak_Synth.argtypes = [c.c_char_p, c.c_size_t, c.c_uint, c.c_int, c.c_uint,
                                    c.c_uint, c.c_void_p, c.c_void_p]
    # Synchronous retrieval, do not exit the process if voice data is unavailable.
    rate = engine.espeak_Initialize(2, 100, os.fsencode(get_data_path()), 0x8000)
    if rate <= 0:
        raise RuntimeError("Voice data unavailable")
    return engine, rate


def speak(text: str, language: str) -> bytes:
    pcm = bytearray()

    @_callback
    def collect(data, length, _events):
        if data and length > 0:
            pcm.extend(c.string_at(data, length * 2))
        return int(len(pcm) > _MAX_PCM)

    with _lock:
        engine, rate = _engine()
        if engine.espeak_SetVoiceByName(language.encode("ascii")):
            raise RuntimeError("Voice unavailable")
        engine.espeak_SetSynthCallback(collect)
        try:
            # UTF-8 plain text without SSML or phoneme directives.
            content = text.replace("\0", " ").encode("utf-8")
            result = engine.espeak_Synth(content, len(content) + 1, 0, 1, 0, 1, None, None)
        finally:
            engine.espeak_SetSynthCallback(_callback())
    if result or not pcm or len(pcm) > _MAX_PCM:
        raise RuntimeError("Speech synthesis failed")
    output = io.BytesIO()
    with wave.open(output, "wb") as audio:
        audio.setparams((1, 2, rate, 0, "NONE", "not compressed"))
        audio.writeframes(pcm)
    return output.getvalue()
