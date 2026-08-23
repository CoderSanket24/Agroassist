from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware
from routers import disease_detection

app = FastAPI()

origins = [
    "http://localhost:8080",
]

app.add_middleware(
    CORSMiddleware,
    allow_origins=origins,
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"]
)

app.include_router(disease_detection.router)

@app.get('/')
async def health():
    return{'message':'hello world'}