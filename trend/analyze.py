"""Generate a BeatReel template from a short reference in a GPU worker."""
import json
import os
import subprocess
import sys
import tempfile
from pathlib import Path

import numpy as np
from PIL import Image

EFFECTS = ("none", "fade", "blur", "zoom", "whip", "flash", "shake", "spin", "glitch", "leak")
FPS = 25


def decode(video, size):
    width, height = size
    frames = subprocess.check_output([
        "ffmpeg", "-nostdin", "-v", "error", "-i", str(video), "-t", "60",
        "-vf", f"fps={FPS},scale={width}:{height}", "-an", "-f", "rawvideo",
        "-pix_fmt", "rgb24", "pipe:1"
    ])
    return np.frombuffer(frames, dtype=np.uint8).reshape(-1, height, width, 3)


def boundaries(video):
    import onnxruntime as rt
    import hashlib
    path = os.getenv("TRANSNET_MODEL")
    if not path:
        from huggingface_hub import hf_hub_download
        path = hf_hub_download("edgetools/transnetv2", "transnetv2.onnx")
    if hashlib.sha256(Path(path).read_bytes()).hexdigest() != "c4d54a682bace32f25136ef83ca2c9d403e8f8193775efeb995172a0d95a8e0c":
        raise ValueError("Unexpected TransNet model version")
    model = rt.InferenceSession(path, providers=["CPUExecutionProvider"])
    frames = decode(video, (48, 27))
    if not len(frames):
        raise ValueError("No video frames")
    padded = np.pad(frames, ((25,75),(0,0),(0,0),(0,0)), mode="edge")
    scores = np.concatenate([
        model.run(None, {"input": padded[None,i:i+100].astype(np.float32)})[0][0,25:75,0]
        for i in range(0,len(frames),50)
    ])[:len(frames)]
    active = np.flatnonzero(scores.reshape(-1) >= 0.5)
    groups = np.split(active, np.flatnonzero(np.diff(active) > 1) + 1)
    starts = [0]
    for group in groups:
        if len(group):
            cut = int(group[np.argmax(scores.reshape(-1)[group])]) + 1
            if cut - starts[-1] >= 3 and len(frames) - cut >= 3:
                starts.append(cut)
    return starts + [len(frames)]


def classify(video, cuts):
    from transformers import AutoProcessor, BitsAndBytesConfig, Qwen2_5_VLForConditionalGeneration
    import torch
    model_id = "Qwen/Qwen2.5-VL-7B-Instruct"
    model = Qwen2_5_VLForConditionalGeneration.from_pretrained(
        model_id, device_map="auto", torch_dtype=torch.float16,
        quantization_config=BitsAndBytesConfig(load_in_4bit=True))
    processor = AutoProcessor.from_pretrained(model_id)
    frames = decode(video, (224, 224))
    labels = ["none"]
    for cut in cuts[1:-1]:
        images = [Image.fromarray(frames[min(len(frames)-1, max(0, cut+d))]) for d in (-6,-3,-1,0,1,3,6)]
        prompt = "These frames span one edit in order. Name only its visible transition from: " + ", ".join(EFFECTS) + ". Use none for a hard cut or uncertain result."
        content = [{"type":"image"} for _ in images] + [{"type":"text","text":prompt}]
        text = processor.apply_chat_template([{"role":"user","content":content}], tokenize=False, add_generation_prompt=True)
        inputs = processor(text=[text], images=images, return_tensors="pt").to(model.device)
        with torch.inference_mode():
            output = model.generate(**inputs, max_new_tokens=8, do_sample=False)
        label = processor.decode(output[0, inputs.input_ids.shape[1]:], skip_special_tokens=True).strip().lower().strip(".")
        labels.append(label if label in EFFECTS else "none")
    return labels


def analyze(video, name):
    cuts = json.loads(subprocess.check_output([sys.executable, __file__, "--cuts", str(video)], text=True))
    labels = classify(video, cuts) if len(cuts)>2 else ["none"]
    return {"version":1,"name":name[:80],"clips":[{"duration":(b-a)/FPS,"transition":label}
            for a,b,label in zip(cuts, cuts[1:], labels)]}


if __name__ == "__main__":
    if sys.argv[1] == "--cuts":
        from contextlib import redirect_stdout
        with redirect_stdout(sys.stderr):
            cuts = boundaries(sys.argv[2])
        print(json.dumps(cuts))
    else:
        video, name, output = sys.argv[1:]
        Path(output).write_text(json.dumps(analyze(video, name), ensure_ascii=False))
