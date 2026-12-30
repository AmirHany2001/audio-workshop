"""What one separation job does, with no Modal in it, so it can be tested on any machine that has ffmpeg.

The worker holds no storage or database credentials: everything it may read or write arrives as presigned URLs that
work for one job only. Those URLs carry a signature, so they are never logged or put into an error message.
"""
import shutil
import subprocess
import tempfile
import urllib.parse
import urllib.request
from pathlib import Path

# mode -> (model, stems the caller gets). Chosen by ear in the spike, see ADR-005.
MODES = {
    "TWO": ("htdemucs", ("vocals", "music")),
    "FOUR": ("htdemucs_ft", ("vocals", "drums", "bass", "other")),
}
MAX_INPUT_BYTES = 150 * 1024 * 1024
MAX_SECONDS = 485  # eight minutes and a little, for encoder padding
BITRATE = "192k"  # the application's standard MP3, see ADR-010
DEMUCS_TIMEOUT_SECONDS = 780
NETWORK_TIMEOUT_SECONDS = 60


class Rejected(Exception):
    """The job can never succeed, so it is answered with a code and not retried."""

    def __init__(self, code):
        super().__init__(code)
        self.code = code


class Transient(Exception):
    """Worth one more attempt. Carries only a code, never a URL."""


def validate(request, allow_http=False):
    """Returns (mode, input_url, output_urls) or raises ValueError."""
    if not isinstance(request, dict):
        raise ValueError("the request must be an object")
    mode = request.get("mode")
    if mode not in MODES:
        raise ValueError("unknown mode")
    outputs = request.get("outputs")
    if not isinstance(outputs, dict) or set(outputs) != set(MODES[mode][1]):
        raise ValueError("outputs must name exactly the stems of the mode")
    schemes = ("https", "http") if allow_http else ("https",)
    for url in [request.get("input_url"), *outputs.values()]:
        if not isinstance(url, str) or urllib.parse.urlsplit(url).scheme not in schemes:
            raise ValueError("every URL must be https")
    return mode, request["input_url"], outputs


def run_job(request, separate_stems, allow_http=False):
    """Downloads the song, separates it, uploads one MP3 per stem and reports their sizes and lengths.

    separate_stems(model, input_file, folder) must leave vocals.wav, drums.wav, bass.wav and other.wav in folder.
    """
    try:
        mode, input_url, outputs = validate(request, allow_http)
    except ValueError:
        return {"ok": False, "error": "BAD_REQUEST"}
    model, stems = MODES[mode]
    with tempfile.TemporaryDirectory() as temp:
        work = Path(temp)
        source = work / "input.mp3"
        try:
            _download(input_url, source)
            if _duration_seconds(source) > MAX_SECONDS:
                raise Rejected("TOO_LONG")
            raw = work / "raw"
            raw.mkdir()
            separate_stems(model, source, raw)
            report = {}
            for stem in stems:
                encoded = work / f"{stem}.mp3"
                _encode(_parts(raw, stem), encoded)
                report[stem] = {"bytes": encoded.stat().st_size,
                                "duration_ms": round(_duration_seconds(encoded) * 1000)}
            # upload only when every stem exists, so a failed job never leaves half a result behind
            for stem in stems:
                _upload(work / f"{stem}.mp3", outputs[stem])
        except Rejected as rejected:
            return {"ok": False, "error": rejected.code}
    return {"ok": True, "stems": report}


def _parts(raw, stem):
    # "music" is everything except the voice, summed from the decoded stems and encoded once
    names = ("drums", "bass", "other") if stem == "music" else (stem,)
    return [raw / f"{name}.wav" for name in names]


def demucs(model, input_file, folder):
    """The real separator. clamp keeps the stems at their true levels; the default rescales each one differently."""
    out = folder / "demucs"
    try:
        subprocess.run(
            ["python", "-m", "demucs", "-n", model, "-d", "cuda", "--clip-mode", "clamp", "-o", str(out),
             str(input_file)],
            check=True, timeout=DEMUCS_TIMEOUT_SECONDS)
    except (subprocess.CalledProcessError, subprocess.TimeoutExpired) as failure:
        raise Transient("MODEL_FAILED") from failure
    for wav in (out / model / input_file.stem).glob("*.wav"):
        shutil.move(wav, folder / wav.name)


def _download(url, target):
    try:
        with urllib.request.urlopen(url, timeout=NETWORK_TIMEOUT_SECONDS) as response, target.open("wb") as file:
            received = 0
            while chunk := response.read(1024 * 1024):
                received += len(chunk)
                if received > MAX_INPUT_BYTES:
                    raise Rejected("TOO_LARGE")
                file.write(chunk)
    except OSError:
        # "from None": the original error may carry the signed URL
        raise Transient("DOWNLOAD_FAILED") from None


def _upload(source, url):
    request = urllib.request.Request(url, data=source.read_bytes(), method="PUT",
                                     headers={"Content-Type": "audio/mpeg"})
    try:
        with urllib.request.urlopen(request, timeout=NETWORK_TIMEOUT_SECONDS):
            pass
    except OSError:
        raise Transient("UPLOAD_FAILED") from None


def _duration_seconds(path):
    result = subprocess.run(
        ["ffprobe", "-v", "error", "-protocol_whitelist", "file", "-f", "mp3", "-show_entries", "format=duration",
         "-of", "csv=p=0", str(path)],
        capture_output=True, text=True, timeout=60)
    try:
        return float(result.stdout.strip())
    except ValueError:
        raise Rejected("BAD_INPUT") from None


def _encode(parts, target):
    inputs = [argument for part in parts for argument in ("-i", str(part))]
    mix = ["-filter_complex", f"amix=inputs={len(parts)}:normalize=0"] if len(parts) > 1 else []
    try:
        subprocess.run(
            ["ffmpeg", "-nostdin", "-loglevel", "error", "-y", *inputs, *mix, "-ar", "44100", "-ac", "2",
             "-c:a", "libmp3lame", "-b:a", BITRATE, str(target)],
            check=True, timeout=300)
    except (subprocess.CalledProcessError, subprocess.TimeoutExpired) as failure:
        raise Transient("ENCODE_FAILED") from failure


def call_state(get_result, expired_errors):
    """Turns "ask a spawned call for its result without waiting" into the answer the application reads."""
    try:
        result = get_result()
    except TimeoutError:  # the built-in one: no result yet
        return {"status": "RUNNING"}
    except expired_errors:
        return {"status": "FAILED", "error": "EXPIRED"}
    except Exception:  # the job itself failed, also after its retry
        return {"status": "FAILED", "error": "WORKER_FAILED"}
    if result.get("ok"):
        return {"status": "DONE", "stems": result["stems"]}
    return {"status": "FAILED", "error": result.get("error", "WORKER_FAILED")}
