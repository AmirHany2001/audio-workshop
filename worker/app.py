"""The Demucs worker on Modal (ADR-005). Deploy from this folder with: python -m modal deploy app.py

POST /jobs        {"mode": "TWO"|"FOUR", "input_url": ..., "outputs": {stem: url}}  ->  {"job_id": ...}
GET  /jobs/{id}   ->  {"status": "RUNNING"|"DONE"|"FAILED", ...}

Both need a Modal proxy auth token (headers Modal-Key and Modal-Secret); Modal refuses the request before any of
our code, and before anything is billed, when they are missing.
"""
import modal

import separation_core

app = modal.App("split-separation")

worker_image = (
    modal.Image.debian_slim(python_version="3.11")
    .apt_install("ffmpeg")
    .pip_install("torch==2.5.1", "torchaudio==2.5.1", "numpy<2", "demucs==4.0.1",
                 "soundfile==0.12.1")  # without it torchaudio cannot write the WAV stems
    # the weights are baked into the image: a job never downloads them, and they cannot change under us
    .run_commands("python -c \"from demucs.pretrained import get_model; "
                  "get_model('htdemucs'); get_model('htdemucs_ft')\"")
    .add_local_python_source("separation_core")
)

web_image = (
    modal.Image.debian_slim(python_version="3.11")
    .pip_install("fastapi[standard]==0.115.6")
    .add_local_python_source("separation_core")
)


# max_containers bounds what a burst of requests can cost; one retry, as agreed
# A T4 separates about three times faster than 8 CPU cores, and costs less per song (measured 2026-12-31, ADR-005).
@app.function(image=worker_image, gpu="T4", cpu=2.0, memory=8192, timeout=900, max_containers=2, scaledown_window=2,
              retries=modal.Retries(max_retries=1, initial_delay=5.0))
def separate(request: dict) -> dict:
    return separation_core.run_job(request, separation_core.demucs)


@app.function(image=web_image)
@modal.asgi_app(requires_proxy_auth=True)
def api():
    from fastapi import FastAPI, HTTPException

    web = FastAPI(docs_url=None, redoc_url=None, openapi_url=None)

    @web.post("/jobs", status_code=202)
    def submit(request: dict):
        try:
            separation_core.validate(request)
        except ValueError as invalid:
            raise HTTPException(status_code=400, detail=str(invalid)) from None
        return {"job_id": separate.spawn(request).object_id}

    @web.get("/jobs/{job_id}")
    def status(job_id: str):
        return separation_core.call_state(
            lambda: modal.FunctionCall.from_id(job_id).get(timeout=0),
            (modal.exception.OutputExpiredError, modal.exception.NotFoundError, modal.exception.InvalidError))

    return web
