from contextlib import asynccontextmanager
import logging

from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware
from starlette.concurrency import run_in_threadpool

from routers import disease_detection, speech


logging.basicConfig(level=logging.INFO)


@asynccontextmanager
async def lifespan(app: FastAPI):
    await run_in_threadpool(disease_detection.load_models)
    app.state.disease_models_ready = True
    try:
        yield
    finally:
        app.state.disease_models_ready = False
        disease_detection.clear_models()


app = FastAPI(title="Agroassist Vision and Speech", version="1.0.0", lifespan=lifespan)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["http://localhost:8080"],
    allow_credentials=True,
    allow_methods=["GET", "POST", "OPTIONS"],
    allow_headers=["Authorization", "Content-Type"],
)

app.include_router(disease_detection.router)
app.include_router(speech.router)


@app.get("/health")
async def health():
    ready = disease_detection.models_ready()
    return {"status": "ready" if ready else "not_ready", "modelsLoaded": ready}
