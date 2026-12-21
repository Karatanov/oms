"""Package a pinned DB-IP Country Lite snapshot; never handles visitor addresses."""
import argparse
import gzip
import hashlib
import json
import os
from pathlib import Path
import tempfile
from urllib.parse import urlsplit
from urllib.request import Request, urlopen


def install(source, destination, archive=None):
    metadata = json.loads(Path(source).read_text(encoding="utf-8"))
    url = urlsplit(metadata["url"])
    if url.scheme != "https" or url.hostname != "download.db-ip.com":
        raise ValueError("Expected the official HTTPS DB-IP download")
    if archive is None:
        with urlopen(Request(metadata["url"], headers={"User-Agent": "OMS-GeoIP-build/1.0"}), timeout=60) as response:
            payload = response.read(16 * 1024 * 1024 + 1)
    else:
        payload = Path(archive).read_bytes()
    if len(payload) > 16 * 1024 * 1024 or hashlib.sha256(payload).hexdigest() != metadata["sha256"]:
        raise ValueError("GeoIP archive checksum/size verification failed")
    import io
    with gzip.GzipFile(fileobj=io.BytesIO(payload)) as compressed:
        database = compressed.read(64 * 1024 * 1024 + 1)
    if len(database) > 64 * 1024 * 1024 or b"\xab\xcd\xefMaxMind.com" not in database[-128 * 1024:]:
        raise ValueError("Invalid or oversized MMDB payload")
    destination = Path(destination)
    destination.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=destination.parent, delete=False) as output:
        temporary = Path(output.name)
        output.write(database)
    try:
        os.chmod(temporary, 0o644)  # Public country data must also be readable by a non-root runtime.
        os.replace(temporary, destination)
    finally:
        temporary.unlink(missing_ok=True)
    print(f"Installed DB-IP Country Lite {metadata['release']}: {len(database)} bytes")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--source", default=str(Path(__file__).with_name("source.json")))
    parser.add_argument("--destination", required=True)
    parser.add_argument("--archive", help="Use a previously downloaded archive (same checksum validation)")
    args = parser.parse_args()
    install(args.source, args.destination, args.archive)
