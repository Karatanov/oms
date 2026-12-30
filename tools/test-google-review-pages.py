"""Offline checks: review pages cannot advertise the production origin."""
import importlib.util
import tempfile
import unittest
import shutil
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("oms_brand_start", ROOT / "deploy/brands/start.py")
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class ReviewPagesTest(unittest.TestCase):
    def test_pages_are_separate_and_noindex(self):
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory) / "web"
            source = Path(directory) / "source"
            shutil.copytree(ROOT / "composeApp/src/webMain/resources", source)
            # Packaging creates app.html from the immutable index shell.
            shutil.copyfile(source / "index.html", source / "app.html")
            module.prepare_review("https://review.example.test", source, target,
                                  {"procurement": "synthetic-procurement-12345", "payments": "synthetic-payments-12345678"})
            for name in ("index.html", "login.html", "privacy.html", "terms.html"):
                page = (target / name).read_text(encoding="utf-8")
                self.assertNotIn("https://ua-oms.com", page)
                self.assertIn("synthetic data only", page)
                self.assertIn('content="noindex,nofollow,noarchive"', page)
                self.assertIn('window.omsReviewSources=', page)
                self.assertIn('https://docs.google.com/spreadsheets/d/synthetic-procurement-12345/edit', page)
            self.assertEqual((target / "robots.txt").read_text(), "User-agent: *\nDisallow: /\n")
            self.assertNotIn("ua-oms.com", (target / "sitemap.xml").read_text())
            self.assertIn("https://ua-oms.com", (source / "login.html").read_text(encoding="utf-8"))

    def test_production_and_invalid_origins_are_rejected(self):
        for origin in ("https://ua-oms.com", "https://www.ua-oms.com", "https://ua-oms.com.",
                       "https://review.test/path", "http://review.test", "https://user@review.test"):
            with self.subTest(origin=origin), self.assertRaises(ValueError):
                module.prepare_review(origin, Path("not-read"), Path("not-created"), {})


if __name__ == "__main__":
    unittest.main()
