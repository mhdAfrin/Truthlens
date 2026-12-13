from fastapi import FastAPI
from pydantic import BaseModel, Field
from classifier import classify

app = FastAPI(title="TruthLens Domain Classifier")

class ClassifyRequest(BaseModel):
    text: str = Field(..., max_length=20000)

@app.get("/health")
def health():
    return {"status": "ok"}

@app.post("/classify")
def classify_article(req: ClassifyRequest):
    return classify(req.text)