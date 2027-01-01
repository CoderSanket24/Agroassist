"""Local ONNX inference for the Marathi-tuned Whisper Small checkpoint."""
import os
from functools import lru_cache
from pathlib import Path

import numpy as np

MODEL = Path(os.getenv("MARATHI_MODEL_DIR", Path(__file__).resolve().parents[1] / ".cache/whisper-small-marathi"))


@lru_cache(maxsize=1)
def _load():
    import onnxruntime as ort
    from faster_whisper.feature_extractor import FeatureExtractor
    from tokenizers import Tokenizer

    options = ort.SessionOptions()
    options.intra_op_num_threads = 4

    def session(name):
        return ort.InferenceSession(str(MODEL / "onnx" / f"{name}_quantized.onnx"), options,
                                    providers=["CPUExecutionProvider"])

    try:
        tokenizer = Tokenizer.from_file(str(MODEL / "tokenizer.json"))
        return (tokenizer, FeatureExtractor(), session("encoder_model"),
                session("decoder_model"), session("decoder_with_past_model"))
    except Exception as exc:
        raise RuntimeError("Cannot load the Marathi model") from exc


def transcribe(samples: np.ndarray) -> str:
    from faster_whisper.vad import get_speech_timestamps

    if not get_speech_timestamps(samples):
        return ""
    tokenizer, features, encoder, decoder, cached_decoder = _load()
    # Whisper expects 30 seconds of mono 16 kHz audio and a language/task prefix.
    mel = features(samples, padding=features.n_samples - len(samples))[None]
    state = encoder.run(None, {"input_features": mel})[0]
    prefix = [tokenizer.token_to_id(f"<|{tag}|>") for tag in
              ("startoftranscript", "mr", "transcribe", "notimestamps")]
    end = tokenizer.token_to_id("<|endoftext|>")
    inputs = {"input_ids": np.array([prefix], dtype=np.int64), "encoder_hidden_states": state}
    cache = {}
    tokens = []
    for _ in range(448 - len(prefix)):
        step = cached_decoder if tokens else decoder
        logits, *values = step.run(None, inputs)
        token = int(np.argmax(logits[0, -1, :end + 1]))
        if token == end:
            return tokenizer.decode(tokens).strip()
        tokens.append(token)
        # The first step produces both encoder and decoder keys. Subsequent steps
        # replace just the decoder keys and reuse the encoder outputs.
        for output, value in zip(step.get_outputs()[1:], values):
            cache[output.name.replace("present.", "past_key_values.")] = value
        inputs = {"input_ids": np.array([[token]], dtype=np.int64), **cache}
    return ""  # Do not present a truncated or looping prediction.
