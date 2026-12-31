import importlib.util
import os
import stat
import tempfile
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location("review_prepare", Path(__file__).resolve().parents[1] / "deploy/google-review/prepare.py")
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class ReviewPrepareTest(unittest.TestCase):
    def test_inactive_private_unique_settings_and_no_overwrite(self):
        with tempfile.TemporaryDirectory() as temporary:
            directory = Path(temporary) / "oms-google-review"
            target = module.prepare(directory, "a" * 40)
            values = dict(line.split("=", 1) for line in target.read_text().splitlines() if not line.startswith("#"))
            self.assertEqual(values["REVIEW_PUBLIC_ORIGIN"], "https://review.ua-oms.com")
            self.assertEqual(values["REVIEW_GOOGLE_PICKER_API_KEY"], "")
            self.assertNotEqual(values["REVIEW_DATABASE_PASSWORD"], values["REVIEW_JWT_SECRET"])
            self.assertGreaterEqual(len(values["REVIEW_JWT_SECRET"]), 64)
            self.assertFalse((directory / ".env").exists())
            if os.name != "nt":
                self.assertEqual(stat.S_IMODE(target.stat().st_mode), 0o600)
            original = target.read_bytes()
            with self.assertRaises(FileExistsError):
                module.prepare(directory, "b" * 40)
            self.assertEqual(target.read_bytes(), original)

    def test_production_target_and_mutable_tag_rejected(self):
        with tempfile.TemporaryDirectory() as temporary:
            with self.assertRaises(ValueError):
                module.prepare(Path(temporary) / "oms", "a" * 40)
            with self.assertRaises(ValueError):
                module.prepare(Path(temporary) / "oms-google-review", "latest")


if __name__ == "__main__":
    unittest.main()
