"""Builds the shipped sound library from sound-library/catalog.json and the CC0 sources.

Run from the repository root:  python sound-library/build.py

Each source (ogg) becomes a standard MP3 (44.1 kHz, stereo, 192 kbit/s, like every clip) whose loudest peak is
brought to -3 dB, so a gain of 100% means about the same loudness for every sound. The results go to
src/main/resources/sounds/ together with the catalog (with the real length and size). The application reads them
from there at start-up (SoundLibrarySync). Needs ffmpeg and ffprobe on the PATH.
"""
import json, os, re, subprocess, sys

ROOT = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(ROOT, "..", "src", "main", "resources", "sounds")
TARGET_PEAK_DB = -3.0


def run(cmd):
    return subprocess.run(cmd, capture_output=True, text=True, check=True)


def peak_db(path):
    r = subprocess.run(["ffmpeg", "-hide_banner", "-nostdin", "-i", path, "-af", "volumedetect", "-f", "null", "-"],
                       capture_output=True, text=True)
    m = re.search(r"max_volume: (-?[0-9.]+) dB", r.stderr)
    if not m:
        sys.exit("cannot measure " + path)
    return float(m.group(1))


def main():
    os.makedirs(OUT, exist_ok=True)
    catalog = json.load(open(os.path.join(ROOT, "catalog.json"), encoding="utf-8"))
    for e in catalog:
        src = os.path.join(ROOT, e["file"])
        dst = os.path.join(OUT, e["slug"] + ".mp3")
        gain = TARGET_PEAK_DB - peak_db(src)
        run(["ffmpeg", "-hide_banner", "-nostdin", "-y", "-loglevel", "error", "-i", src, "-vn", "-map_metadata", "-1",
             "-af", "volume=%.2fdB" % gain, "-ar", "44100", "-ac", "2", "-c:a", "libmp3lame", "-b:a", "192k", dst])
        dur = float(run(["ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", dst]).stdout)
        e["durationMs"] = round(dur * 1000)
        e["sizeBytes"] = os.path.getsize(dst)
        e.pop("file")
    json.dump(catalog, open(os.path.join(OUT, "catalog.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    print(len(catalog), "sounds written to", os.path.normpath(OUT))


main()
