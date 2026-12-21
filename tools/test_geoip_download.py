import gzip
import hashlib
import importlib.util
import json
from pathlib import Path
import tempfile
import unittest

MODULE = Path(__file__).resolve().parents[1] / "deploy/geoip/download.py"
spec = importlib.util.spec_from_file_location("geoip_download", MODULE)
download = importlib.util.module_from_spec(spec)
spec.loader.exec_module(download)


class GeoIpDownloadTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        self.database = b"test-mmdb-payload\xab\xcd\xefMaxMind.com"
        self.payload = gzip.compress(self.database)
        self.archive = self.root / "country.mmdb.gz"
        self.archive.write_bytes(self.payload)
        self.metadata = {"release": "2026-12", "url": "https://download.db-ip.com/free/example.mmdb.gz",
                         "sha256": hashlib.sha256(self.payload).hexdigest()}
        self.source = self.root / "source.json"
        self.target = self.root / "country.mmdb"

    def install(self):
        self.source.write_text(json.dumps(self.metadata), encoding="utf-8")
        download.install(self.source, self.target, self.archive)

    def test_verified_database_is_installed_without_runtime_network(self):
        self.install()
        self.assertEqual(self.database, self.target.read_bytes())

    def test_checksum_failure_preserves_existing_database(self):
        self.target.write_bytes(b"existing database")
        self.metadata["sha256"] = "0" * 64
        with self.assertRaises(ValueError):
            self.install()
        self.assertEqual(b"existing database", self.target.read_bytes())

    def test_wrong_source_and_non_mmdb_payload_are_rejected(self):
        self.metadata["url"] = "http://untrusted.invalid/data"
        with self.assertRaises(ValueError):
            self.install()
        self.metadata["url"] = "https://download.db-ip.com/free/example.mmdb.gz"
        self.payload = gzip.compress(b"not an mmdb")
        self.archive.write_bytes(self.payload)
        self.metadata["sha256"] = hashlib.sha256(self.payload).hexdigest()
        with self.assertRaises(ValueError):
            self.install()
        self.assertFalse(self.target.exists())


if __name__ == "__main__":
    unittest.main()
