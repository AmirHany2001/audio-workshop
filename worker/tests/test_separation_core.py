"""Runs with the standard library and ffmpeg only: python -m unittest discover -s tests -t . (from worker/)."""
import subprocess
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

import separation_core as core


def make_audio(path, seconds, volume=0.2):
    subprocess.run(["ffmpeg", "-nostdin", "-loglevel", "error", "-y", "-f", "lavfi", "-i",
                    f"sine=frequency=440:duration={seconds}", "-af", f"volume={volume}", str(path)], check=True)


class Storage(BaseHTTPRequestHandler):
    files = {}

    def do_GET(self):
        body = self.files.get(self.path)
        self.send_response(200 if body is not None else 404)
        self.end_headers()
        self.wfile.write(body or b"")

    def do_PUT(self):
        self.files[self.path] = self.rfile.read(int(self.headers["Content-Length"]))
        self.send_response(200)
        self.end_headers()

    def log_message(self, *args):
        pass


class RunJobTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.server = ThreadingHTTPServer(("127.0.0.1", 0), Storage)
        threading.Thread(target=cls.server.serve_forever, daemon=True).start()
        cls.base = f"http://127.0.0.1:{cls.server.server_port}"
        with tempfile.TemporaryDirectory() as temp:
            for name, seconds in (("song", 2), ("long", core.MAX_SECONDS + 5)):
                make_audio(Path(temp) / f"{name}.mp3", seconds)
                Storage.files[f"/{name}"] = (Path(temp) / f"{name}.mp3").read_bytes()
        Storage.files["/text"] = b"this is not audio"

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()

    def setUp(self):
        for key in [key for key in Storage.files if key.startswith("/out/")]:
            del Storage.files[key]
        self.models = []

    def fake_demucs(self, model, input_file, folder):
        self.models.append(model)
        for stem in ("vocals", "drums", "bass", "other"):
            make_audio(folder / f"{stem}.wav", 2)

    def request(self, mode, song="/song"):
        return {"mode": mode, "input_url": self.base + song,
                "outputs": {stem: f"{self.base}/out/{stem}" for stem in core.MODES[mode][1]}}

    def run_job(self, request):
        return core.run_job(request, self.fake_demucs, allow_http=True)

    def uploaded(self):
        return sorted(key for key in Storage.files if key.startswith("/out/"))

    def test_two_stems_use_the_normal_model_and_upload_voice_and_music(self):
        result = self.run_job(self.request("TWO"))

        self.assertTrue(result["ok"])
        self.assertEqual(["htdemucs"], self.models)
        self.assertEqual(["/out/music", "/out/vocals"], self.uploaded())
        self.assertAlmostEqual(2000, result["stems"]["music"]["duration_ms"], delta=100)
        self.assertEqual(len(Storage.files["/out/vocals"]), result["stems"]["vocals"]["bytes"])

    def test_four_stems_use_the_finer_model(self):
        result = self.run_job(self.request("FOUR"))

        self.assertTrue(result["ok"])
        self.assertEqual(["htdemucs_ft"], self.models)
        self.assertEqual(["/out/bass", "/out/drums", "/out/other", "/out/vocals"], self.uploaded())

    def test_music_is_the_sum_of_everything_but_the_voice(self):
        self.run_job(self.request("TWO"))

        def mean_volume(body):
            with tempfile.TemporaryDirectory() as temp:
                file = Path(temp) / "stem.mp3"
                file.write_bytes(body)
                log = subprocess.run(["ffmpeg", "-hide_banner", "-i", str(file), "-af", "volumedetect", "-f", "null",
                                      "-"], capture_output=True, text=True, check=True).stderr
            return float(log.split("mean_volume:")[1].split("dB")[0])

        # three equal signals added together are 20*log10(3) = 9.5 dB louder than one of them
        difference = mean_volume(Storage.files["/out/music"]) - mean_volume(Storage.files["/out/vocals"])
        self.assertAlmostEqual(9.5, difference, delta=0.5)

    def test_a_song_over_the_limit_is_rejected_before_the_model_runs(self):
        result = self.run_job(self.request("TWO", "/long"))

        self.assertEqual({"ok": False, "error": "TOO_LONG"}, result)
        self.assertEqual([], self.models)

    def test_a_file_that_is_not_audio_is_rejected(self):
        self.assertEqual({"ok": False, "error": "BAD_INPUT"}, self.run_job(self.request("TWO", "/text")))

    def test_a_failed_download_is_retried_and_its_message_has_no_url(self):
        with self.assertRaises(core.Transient) as raised:
            self.run_job(self.request("TWO", "/missing?signature=secret"))

        self.assertEqual("DOWNLOAD_FAILED", str(raised.exception))
        self.assertIsNone(raised.exception.__cause__)
        self.assertTrue(raised.exception.__suppress_context__)

    def test_a_model_failure_uploads_nothing(self):
        def broken(model, input_file, folder):
            raise core.Transient("MODEL_FAILED")

        with self.assertRaises(core.Transient):
            core.run_job(self.request("FOUR"), broken, allow_http=True)
        self.assertEqual([], self.uploaded())


class ValidateTest(unittest.TestCase):
    def good(self):
        return {"mode": "TWO", "input_url": "https://s/in",
                "outputs": {"vocals": "https://s/v", "music": "https://s/m"}}

    def test_accepts_a_complete_https_request(self):
        self.assertEqual("TWO", core.validate(self.good())[0])

    def test_refuses_what_the_worker_should_never_fetch_or_write(self):
        for change in ({"mode": "SIX"}, {"input_url": "file:///etc/passwd"}, {"input_url": "http://s/in"},
                       {"outputs": {"vocals": "https://s/v"}}, {"outputs": None}):
            with self.subTest(change=change), self.assertRaises(ValueError):
                core.validate({**self.good(), **change})


class CallStateTest(unittest.TestCase):
    class Expired(Exception):
        pass

    def state(self, outcome):
        def get_result():
            if isinstance(outcome, BaseException):
                raise outcome
            return outcome

        return core.call_state(get_result, self.Expired)

    def test_maps_every_outcome_of_a_spawned_call(self):
        self.assertEqual({"status": "RUNNING"}, self.state(TimeoutError()))
        self.assertEqual({"status": "FAILED", "error": "EXPIRED"}, self.state(self.Expired()))
        self.assertEqual({"status": "FAILED", "error": "WORKER_FAILED"}, self.state(RuntimeError("boom")))
        self.assertEqual({"status": "FAILED", "error": "TOO_LONG"}, self.state({"ok": False, "error": "TOO_LONG"}))
        self.assertEqual({"status": "DONE", "stems": {}}, self.state({"ok": True, "stems": {}}))


if __name__ == "__main__":
    unittest.main()
