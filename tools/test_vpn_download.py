import hashlib
import importlib.util
import json
from pathlib import Path
import tempfile
import unittest

MODULE = Path(__file__).resolve().parents[1] / "deploy/vpn/download.py"
spec = importlib.util.spec_from_file_location("vpn_download", MODULE)
download = importlib.util.module_from_spec(spec)
spec.loader.exec_module(download)


class VpnDownloadTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        self.source = self.root / "source.json"
        self.target = self.root / "networks.txt"
        self.metadata = {"snapshotDate": "2026-12-21", "revision": "e" * 40,
                         "files": [{"name": "ipv4.txt"}, {"name": "ipv6.txt"}]}
        self.inputs("8.8.8.0/25\n8.8.8.128/25\n", "2001:4860::/32\n")

    def inputs(self, ipv4, ipv6):
        for text, entry in zip((ipv4, ipv6), self.metadata["files"]):
            data = text.encode("utf-8")
            (self.root / entry["name"]).write_bytes(data)
            entry["sha256"] = hashlib.sha256(data).hexdigest()

    def install(self):
        self.source.write_text(json.dumps(self.metadata), encoding="utf-8")
        download.install(self.source, self.target, self.root)

    def test_offline_install_merges_equivalent_ranges(self):
        self.install()
        self.assertEqual("# OMS known VPN snapshot=2026-12-21\n8.8.8.0/24\n2001:4860::/32\n", self.target.read_text())

    def test_tampering_preserves_existing_database(self):
        self.target.write_text("previous")
        (self.root / "ipv6.txt").write_text("different data")
        with self.assertRaises(ValueError):
            self.install()
        self.assertEqual("previous", self.target.read_text())

    def test_invalid_or_wrong_family_ranges_fail_closed(self):
        for ipv4, ipv6 in [("", "2001:4860::/32"), ("0.0.0.0/0", "2001:4860::/32"),
                           ("8.8.8.1/24", "2001:4860::/32"), ("8.8.8.0/24", "8.8.8.0/24"),
                           ("localhost", "2001:4860::/32")]:
            with self.subTest(ipv4=ipv4, ipv6=ipv6):
                self.inputs(ipv4, ipv6)
                with self.assertRaises(ValueError):
                    self.install()
                self.assertFalse(self.target.exists())

    def test_only_immutable_sources_and_expected_filenames(self):
        self.metadata["revision"] = "main"
        with self.assertRaises(ValueError):
            self.install()
        self.metadata["revision"] = "e" * 40
        self.metadata["files"][0]["name"] = "../unexpected.txt"
        with self.assertRaises(ValueError):
            self.install()


if __name__ == "__main__":
    unittest.main()
