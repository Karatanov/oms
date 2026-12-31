import importlib.util
from pathlib import Path
import unittest

spec = importlib.util.spec_from_file_location('review_restart',
    Path(__file__).with_name('check-google-review-restart.py'))
restart = importlib.util.module_from_spec(spec)
spec.loader.exec_module(restart)


class ReviewRestartGuardTest(unittest.TestCase):
    def fixture(self):
        return {'Name': '/oms-google-review-review-app-1',
                'Config': {'Labels': {'traefik.enable': 'false'}, 'Env': ['OMS_GOOGLE_REVIEW=true']},
                'NetworkSettings': {'Networks': {'oms-google-review-private': {}},
                                    'Ports': {'8080/tcp': [{'HostIp': '127.0.0.1', 'HostPort': '18083'}]}}}

    def test_private_review_passes(self):
        restart.assert_private_app(self.fixture())

    def test_wrong_container_is_rejected(self):
        value = self.fixture()
        value['Name'] = '/oms-oms-1'
        with self.assertRaises(AssertionError):
            restart.assert_private_app(value)

    def test_shared_network_is_rejected(self):
        value = self.fixture()
        value['NetworkSettings']['Networks']['oms-internal'] = {}
        with self.assertRaises(AssertionError):
            restart.assert_private_app(value)

    def test_public_route_is_rejected(self):
        value = self.fixture()
        value['Config']['Labels']['traefik.enable'] = 'true'
        with self.assertRaises(AssertionError):
            restart.assert_private_app(value)

    def test_public_bind_is_rejected(self):
        value = self.fixture()
        value['NetworkSettings']['Ports']['8080/tcp'][0]['HostIp'] = '0.0.0.0'
        with self.assertRaises(AssertionError):
            restart.assert_private_app(value)

    def test_missing_review_marker_is_rejected(self):
        value = self.fixture()
        value['Config']['Env'] = []
        with self.assertRaises(AssertionError):
            restart.assert_private_app(value)


if __name__ == '__main__':
    unittest.main()
