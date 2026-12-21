"""Package pinned known-VPN ranges. No visitor IP is ever used by this script."""
import argparse
from datetime import date
import hashlib
import ipaddress
import json
import os
from pathlib import Path
import re
import tempfile
from urllib.request import Request, urlopen


def install(source, destination, archive_directory=None):
    metadata = json.loads(Path(source).read_text(encoding="utf-8"))
    revision = metadata["revision"]
    if not re.fullmatch(r"[0-9a-f]{40}", revision):
        raise ValueError("Expected an immutable Git revision")
    snapshot = date.fromisoformat(metadata["snapshotDate"])
    if [entry["name"] for entry in metadata["files"]] != ["ipv4.txt", "ipv6.txt"]:
        raise ValueError("Expected both VPN address families")
    networks = []
    for version, entry in zip((4, 6), metadata["files"]):
        if archive_directory is None:
            url = f"https://raw.githubusercontent.com/X4BNet/lists_vpn/{revision}/output/vpn/{entry['name']}"
            with urlopen(Request(url, headers={"User-Agent": "OMS-VPN-build/1.0"}), timeout=60) as response:
                data = response.read(4 * 1024 * 1024 + 1)
        else:
            data = (Path(archive_directory) / entry["name"]).read_bytes()
        if len(data) > 4 * 1024 * 1024 or hashlib.sha256(data).hexdigest() != entry["sha256"]:
            raise ValueError("VPN list checksum/size verification failed")
        entries = [ipaddress.ip_network(line.strip(), strict=True)
                   for line in data.decode("utf-8").splitlines() if line.strip()]
        if not entries or any(net.version != version or net.prefixlen == 0 for net in entries):
            raise ValueError("Invalid or empty VPN address family")
        networks.extend(str(net) for net in ipaddress.collapse_addresses(entries))
    content = (f"# OMS known VPN snapshot={snapshot}\n" + "\n".join(networks) + "\n").encode("utf-8")
    if len(content) > 4 * 1024 * 1024:
        raise ValueError("Oversized VPN database")
    target = Path(destination)
    target.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=target.parent, delete=False) as output:
        temporary = Path(output.name)
        output.write(content)
    try:
        os.chmod(temporary, 0o644)
        os.replace(temporary, target)
    finally:
        temporary.unlink(missing_ok=True)
    print(f"Installed known VPN snapshot {snapshot}: {len(networks)} ranges")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--source", default=str(Path(__file__).with_name("source.json")))
    parser.add_argument("--destination", required=True)
    parser.add_argument("--archive-directory", help="Previously downloaded pinned source files")
    args = parser.parse_args()
    install(args.source, args.destination, args.archive_directory)
