"""Small speech smoke tests, separate from farmer and RAG evaluation."""
import argparse
import tarfile
from pathlib import PurePosixPath
from time import perf_counter
from urllib.request import Request, urlopen
import unicodedata

from fastapi import FastAPI
from fastapi.testclient import TestClient
from routers.speech import router

QUESTIONS = {
    "en": ["When should I plant rice?", "Why are my tomato leaves turning yellow?",
           "When can I start growing wheat?", "What type of soil is suitable for sugarcane?"],
    "hi": ["धान की बुवाई कब करनी चाहिए?", "टमाटर के पत्ते पीले क्यों हो रहे हैं?",
           "गेहूँ की खेती कब शुरू कर सकते हैं?", "गन्ने के लिए कैसी मिट्टी चाहिए?"],
    "mr": ["भाताची पेरणी कधी करावी?", "टोमॅटोची पाने पिवळी का पडतात?",
           "गव्हाची पेरणी कधी करायची?", "उसासाठी कोणती जमीन योग्य आहे?"],
}


def words(text):
    return "".join(c for c in unicodedata.normalize("NFC", text.lower())
                   if not unicodedata.category(c).startswith("P")).split()


def errors(expected, actual):
    row = list(range(len(actual) + 1))
    for i, word in enumerate(expected, 1):
        previous, row = row, [i]
        for j, other in enumerate(actual, 1):
            row.append(min(previous[j] + 1, row[-1] + 1, previous[j - 1] + (word != other)))
    return row[-1]


def natural_clips(lang):
    # Stream a bounded prefix of the public test archive without extracting files to disk.
    locale = "en_us" if lang == "en" else lang + "_in"
    url = f"https://huggingface.co/datasets/google/fleurs/resolve/main/data/{locale}/"
    with urlopen(url + "test.tsv", timeout=40) as source:
        rows = (line.decode("utf-8").split("\t") for line in source)
        references = {row[1]: row[3] for row in rows if len(row) > 4}
    request = Request(url + "audio/test.tar.gz", headers={"Range": "bytes=0-7999999"})
    with urlopen(request, timeout=60) as stream, tarfile.open(fileobj=stream, mode="r|gz") as archive:
        count = 0
        for member in archive:
            name = PurePosixPath(member.name).name
            if not member.isfile() or name not in references or member.size > 2_000_000:
                continue
            data = archive.extractfile(member).read()
            if data.startswith(b"RIFF"):
                yield name, references[name], data
                count += 1
                if count == 4:
                    return
        raise ValueError("Not enough FLEURS test clips")


def synthetic_clips(client, lang, questions):
    for question in questions:
        wav = client.post("/speech/synthesize", json={"language": lang, "text": question})
        wav.raise_for_status()
        yield question, question, wav.content


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--fleurs", action="store_true", help="Stream public FLEURS speech instead of local TTS")
    args = parser.parse_args()
    app = FastAPI()
    app.include_router(router)
    with TestClient(app) as client:
        for lang, questions in QUESTIONS.items():
            total = mistakes = 0
            timings = []
            clips = natural_clips(lang) if args.fleurs else synthetic_clips(client, lang, questions)
            for name, text, audio in clips:
                start = perf_counter()
                response = client.post("/speech/transcribe", data={"language": lang},
                                       files={"audio": ("test.wav", audio, "audio/wav")})
                timings.append(perf_counter() - start)
                if response.status_code != 422:
                    response.raise_for_status()
                transcript = response.json().get("text", "")
                print(lang, name, "->", len(words(transcript)) if args.fleurs else transcript)
                total += len(words(text))
                mistakes += errors(words(text), words(transcript))
            print(f"{lang} word error rate: {mistakes}/{total} ({mistakes / total:.1%})")
            print(f"{lang} transcription seconds (first request includes any model loading):",
                  ", ".join(f"{value:.2f}" for value in timings))


if __name__ == "__main__":
    main()
