"""Fetch pinned external sources locally. No extraction, build, install or upload."""
from pathlib import Path, PurePosixPath
from urllib.parse import urlsplit
from urllib.request import urlopen
import argparse
import base64
import hashlib
import json
import time

HOSTS = {"android.googlesource.com", "dl.google.com", "repo.maven.apache.org"}
LIMIT = 64 * 1024 * 1024


def check_url(url):
    address = urlsplit(url)
    if address.scheme != "https" or address.netloc not in HOSTS:
        raise ValueError("Unexpected origin")


def obtain(folder, relative, url, expected, encoded=False):
    check_url(url)
    name = PurePosixPath(relative)
    if not name.parts or name.is_absolute() or ".." in name.parts or "\\" in relative or ":" in relative:
        raise ValueError("Invalid source name")
    path = folder / name
    if not path.resolve().is_relative_to(folder.resolve()):
        raise ValueError("Outside destination")
    if path.exists():
        data = path.read_bytes()
    else:
        for attempt in range(3):
            try:
                with urlopen(url, timeout=40) as response:
                    check_url(response.geturl())
                    data = response.read(LIMIT + 1)
                break
            except OSError:
                if attempt == 2:
                    raise
                time.sleep(2 ** attempt)
        if len(data) > LIMIT:
            raise ValueError("Oversized source archive")
        if encoded:
            data = base64.b64decode(data)
    if hashlib.sha256(data).hexdigest() != expected:
        raise ValueError("Source checksum differs for " + relative)
    if not path.exists():
        path.parent.mkdir(parents=True, exist_ok=True)
        with path.open("xb") as file:
            file.write(data)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("destination", type=Path)
    out = parser.parse_args().destination
    doc = json.loads(Path(__file__).with_name("dependencies.json").read_text(encoding="utf-8-sig"))
    for entry in doc["dependencies"]:
        item = entry["source"]
        url = item["url"]
        obtain(out / "maven", url.split("/")[-1], url, item["sha256"])
    native = doc["native"]
    for item in native["sources"]:
        name = item["name"]
        obtain(out / "cpp", name, native["source_url"] + name + "?format=TEXT", item["sha256"], True)
    print("Verified", len(doc["dependencies"]), "Maven inputs and", len(native["sources"]), "C++ inputs")


if __name__ == "__main__":
    main()
