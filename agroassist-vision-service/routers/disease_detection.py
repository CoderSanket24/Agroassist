from fastapi import APIRouter

router = APIRouter()

@router.post("/predict")
async def predict_disease():
    return {"message":"successfully detected disease tomato early bite"}