"""Two silent-ish files with real titles and covers, so the pictures for the website show the app as a listener sees it.
YouTube does not play for GitHub's machines. Nothing here is kept: the covers come from Apple's public search.  python make_shots.py <folder>"""
import json, pathlib, subprocess, sys, urllib.parse, urllib.request, wave
import numpy as np
from mutagen.mp4 import MP4, MP4Cover

out = pathlib.Path(sys.argv[1]); out.mkdir(parents=True, exist_ok=True)
def found(title, artist):
    ask = "https://itunes.apple.com/search?" + urllib.parse.urlencode({"term": f"{title} {artist}", "entity": "song", "limit": 25})
    return next(r for r in json.loads(urllib.request.urlopen(ask, timeout=30).read())["results"] if r["artistName"] == artist and r["trackName"] == title)["artworkUrl100"].replace("100x100", "1000x1000")

SINGLE = "https://yt3.googleusercontent.com/R_cjQK3wwLPEzri1jerx-79zgzGocoKvwGU3NMONaTsaMM0Idd641pfB8r5jgfpn6I8JAoFtf9RBIcI=w1000-h1000-l90-rj"
for title, artist, album, seconds, root, cover in [("Blinding Lights", "The Weeknd", "Blinding Lights", 200, 87.3, SINGLE), ("Amazing Grace", "Judy Collins", "Whales & Nightingales", 232, 98.0, None)]:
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
    tags["covr"] = [MP4Cover(urllib.request.urlopen(cover or found(title, artist), timeout=30).read(), MP4Cover.FORMAT_JPEG)]
    tags.save()
