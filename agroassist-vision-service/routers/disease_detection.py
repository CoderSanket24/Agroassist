from fastapi import APIRouter, UploadFile, Form, HTTPException
from ultralytics import YOLO
# from uuid import uuid4
# import os
import io
from PIL import Image

router = APIRouter()

MODEL1_PATH = "yolo/model1.pt"
MODEL2_PATH = "yolo/model2.pt"

MODEL1_CROPS = ['apple', 'blueberry', 'cherry', 'corn', 'grape', 'orange', 'peach', 
                'pepper', 'potato', 'raspberry', 'soybean', 'squash', 'strawberry', 'tomato']
MODEL2_CROPS = ['banana', 'cauliflower', 'chilli', 'groundnut', 'radish']

@router.post("/predict")
async def predict_disease(file:UploadFile, crop:str=Form(...)):
    try:
        # ext = file.filename.split(".")[-1]
        # file_name = f"{uuid4()}.{ext}"
        # file_path = os.path.join("uploads", file_name)

        contents = await file.read()

        image = Image.open(io.BytesIO(contents)).convert("RGB")

        # with open(file_path, "wb") as f:
        #     f.write(contents)

        model1 = YOLO(MODEL1_PATH)

        model2 = YOLO(MODEL2_PATH)

        model1.info()

        model2.info()

        results = model1(image) if MODEL1_CROPS.__contains__(crop) else model2(image)

        if len(results)==0 or len(results[0].boxes)==0:
            return {"message":"unable to detect disease", "crop":crop}

        boxes=results[0].boxes;
        confidences=boxes.conf.tolist()
        classes=boxes.cls.tolist()

        top_idx=confidences.index(max(confidences))
        disease_name=model1.names[int(classes[top_idx])]
        confidence=confidences[top_idx]

        print(disease_name, confidence)

        return {"message":f"successfully detected disease {disease_name} with confidence {confidence}", "crop":crop}
    except Exception as e:
        raise HTTPException(status_code=500, detail=str(e))