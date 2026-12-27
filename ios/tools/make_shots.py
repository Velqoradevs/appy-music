"""Two silent-ish files with real titles and covers, so the pictures for the website show the app as a listener sees it.
YouTube does not play for GitHub's machines. Nothing here is kept: the covers come from Apple's public search.  python make_shots.py <folder>"""
import json, pathlib, subprocess, sys, urllib.parse, urllib.request, wave
import numpy as np
from mutagen.mp4 import MP4, MP4Cover

out = pathlib.Path(sys.argv[1]); out.mkdir(parents=True, exist_ok=True)
for title, artist, album, seconds, root in [("Blinding Lights", "The Weeknd", "After Hours", 200, 87.3), ("Amazing Grace", "Judy Collins", "Whales & Nightingales", 232, 98.0)]:
    t = np.arange(int(seconds * 22050)) / 22050
    beat = np.exp(-(t % (60 / 85.5)) * 9)
    x = np.sin(2 * np.pi * root * t) * beat * 0.3
    file = out / f"{title}.wav"
    with wave.open(str(file), "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(22050); w.writeframes((x * 32000).astype("<i2").tobytes())
    song = out / f"{title}.m4a"
    subprocess.run(["afconvert", "-f", "m4af", "-d", "aac", str(file), str(song)], check=True)
    file.unlink()
    tags = MP4(song)
    tags["\xa9nam"], tags["\xa9ART"], tags["\xa9alb"] = title, artist, album
    ask = "https://itunes.apple.com/search?" + urllib.parse.urlencode({"term": f"{title} {artist}", "entity": "song", "limit": 1})
    found = json.loads(urllib.request.urlopen(ask, timeout=30).read())["results"]
    if found:
        tags["covr"] = [MP4Cover(urllib.request.urlopen(found[0]["artworkUrl100"].replace("100x100", "1000x1000"), timeout=30).read(), MP4Cover.FORMAT_JPEG)]
    tags.save()
