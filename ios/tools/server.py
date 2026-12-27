"""A music server for the tests, speaking the little of Subsonic that Appy Music asks for.  python server.py <folder of test songs>"""
import hashlib, json, pathlib, subprocess, sys, tempfile, wave
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

made = pathlib.Path(tempfile.mkdtemp())
songs = {}
for i, (title, wav) in enumerate(zip(("Harbour Lights", "Slow Tide"), sorted(pathlib.Path(sys.argv[1]).glob("*.wav")))):
    with wave.open(str(wav)) as w: seconds = w.getnframes() // w.getframerate()
    for kind, how in (("flac", ["-f", "flac", "-d", "flac"]), ("m4a", ["-f", "m4af", "-d", "aac"])):
        subprocess.run(["afconvert", *how, str(wav), str(made / f"{i}.{kind}")], check=True)
    songs[str(i)] = {"id": str(i), "title": title, "artist": "Test Band", "album": "Server Songs", "duration": seconds, "track": i + 1}

class Server(BaseHTTPRequestHandler):
    def do_GET(self):
        at = urlparse(self.path); q = {k: v[0] for k, v in parse_qs(at.query).items()}
        if q.get("t") != hashlib.md5(("sesame" + q.get("s", "")).encode()).hexdigest():
            return self.answer(status="failed", error={"code": 40, "message": "Wrong username or password"})
        if at.path == "/rest/ping.view": return self.answer()
        if at.path == "/rest/search3.view":
            words = q["query"].lower().split()
            return self.answer(searchResult3={"song": [s for s in songs.values() if all(w in f"{s['title']} {s['artist']}".lower() for w in words)]})
        if at.path == "/rest/stream.view" and q.get("id") in songs:
            kind = "flac" if q.get("format") == "raw" else "m4a"
            return self.send((made / f"{q['id']}.{kind}").read_bytes(), "audio/" + kind)
        self.send_error(404)

    def answer(self, status="ok", **more):
        self.send(json.dumps({"subsonic-response": {"status": status, "version": "1.16.1", **more}}).encode(), "application/json")

    def send(self, body, kind):
        self.send_response(200); self.send_header("Content-Type", kind); self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)

ThreadingHTTPServer(("127.0.0.1", 8123), Server).serve_forever()
