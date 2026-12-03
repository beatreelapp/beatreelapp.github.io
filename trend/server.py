"""Private authoring server. Run on loopback behind an authenticated HTTPS proxy."""
import asyncio
import tempfile
from pathlib import Path
from fastapi import FastAPI, File, Form, HTTPException, UploadFile
from fastapi.responses import FileResponse
from starlette.concurrency import run_in_threadpool
from analyze import analyze

app = FastAPI(docs_url=None, redoc_url=None)
lock = asyncio.Lock()
root = Path(__file__).resolve().parents[1]


@app.get("/")
def editor():
    return FileResponse(root / "index.html")


@app.get("/trend/status")
def status():
    return {"service":"beatreel-trend","version":1}


@app.post("/trend/analyze")
async def analyze_upload(file: UploadFile = File(), name: str = Form(max_length=80)):
    if lock.locked():
        raise HTTPException(409, "Analysis in progress")
    async with lock:
        with tempfile.TemporaryDirectory() as folder:
            video = Path(folder) / "reference"
            with video.open("wb") as stream:
                while data := await file.read(1024 * 1024):
                    if stream.tell()+len(data)>96*1024*1024:
                        raise HTTPException(413, "Maximum reference size is 96 MB")
                    stream.write(data)
            return await run_in_threadpool(analyze, video, name)
