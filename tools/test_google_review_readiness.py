import importlib.util
from pathlib import Path
import unittest

spec = importlib.util.spec_from_file_location('review_readiness',
    Path(__file__).with_name('check-google-review-readiness.py'))
readiness = importlib.util.module_from_spec(spec)
spec.loader.exec_module(readiness)


class ReviewReadinessTest(unittest.TestCase):
    def test_missing_dns_is_pending(self):
        self.assertEqual('PENDING', readiness.dns_state([]))

    def test_only_approved_address_is_ready(self):
        self.assertEqual('READY', readiness.dns_state(['2.24.162.154', '2.24.162.154']))

    def test_different_address_blocks_activation(self):
        self.assertEqual('BLOCKED', readiness.dns_state(['192.0.2.1']))

    def test_mixed_addresses_block_activation(self):
        self.assertEqual('BLOCKED', readiness.dns_state(['2.24.162.154', '192.0.2.1']))

    def test_unconfigured_ipv6_blocks_activation(self):
        self.assertEqual('BLOCKED', readiness.dns_state(['2.24.162.154', '2001:db8::1']))


if __name__ == '__main__':
    unittest.main()
