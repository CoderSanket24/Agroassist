from fastapi import APIRouter, UploadFile, Form
from ultralytics import YOLO
from uuid import uuid4
import os

router = APIRouter()

MODEL1_PATH = "yolo/model1.pt"
MODEL2_PATH = "yolo/model2.pt"

MODEL1_CROPS = ['apple', 'blueberry', 'cherry', 'corn', 'grape', 'orange', 'peach', 
                'pepper', 'potato', 'raspberry', 'soybean', 'squash', 'strawberry', 'tomato']
MODEL2_CROPS = ['banana', 'cauliflower', 'chilli', 'groundnut', 'radish']

@router.post("/predict")
async def predict_disease(file:UploadFile, crop:str=Form(...)):
    try:
        ext = file.filename.split(".")[-1]
        file_name = f"{uuid4()}.{ext}"
        file_path = os.path.join("uploads", file_name)

        contents = await file.read()
        with open(file_path, "wb") as f:
            f.write(contents)

        # model1 = YOLO(MODEL1_PATH)

        # model1.info()

        # results = model1(file_path)

        # print(results)

        return {"message":"successfully detected disease tomato early bite", "crop":crop}
    except Exception as e:
        print(e)