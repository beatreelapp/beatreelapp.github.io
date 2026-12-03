# BeatReel trend templates

The private GPU authoring worker analyzes the first 60 seconds of a reference. TransNetV2 finds boundaries on a 25 fps timebase. Qwen2.5-VL-7B-Instruct classifies seven frames around each boundary into transitions supported by Edit. This first version transfers cut timing and approximate transitions. It does not infer a song, speed ramps, or effects between cuts.

## Kaggle batch
Open kaggle.ipynb in a private GPU notebook with internet enabled. Attach a private dataset containing reference.mp4. The parent directory supplies the template name. Run the first two cells and download trend.json. For an optional silent Editly preview, include one replacement file per slot, named slot01.mp4, slot02.mp4 and so on. The preview adapter approximates a subset of transitions. The BeatReel editor is the authoritative preview.

## Private authoring server
Use a Linux NVIDIA GPU host with FFmpeg, PyTorch CUDA and Python. Install the additional dependencies and launch the editor on loopback:

    pip install 'transformers==4.51.3' accelerate bitsandbytes onnxruntime pillow fastapi python-multipart uvicorn
    uvicorn server:app --app-dir trend --host 127.0.0.1 --port 8000

Use an SSH tunnel or an authenticated reverse proxy to access the private worker. Open its root page, select Edit > Frame > Analyze trend, then export the template. The static APK supports import without a GPU connection. In Edit > Frame, import the JSON and tap its name to apply it to the current clips. Extra source time is skipped evenly between slots. Undo restores the previous timeline.
