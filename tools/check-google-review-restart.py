"""Opt-in restart of the private review APP only, with persistence checks.

No production container is inspected, changed or used as a data source. Review
credentials, bearer tokens and cookies remain in memory and are never printed.
"""
import argparse
import json
import subprocess
import time
import urllib.request
from pathlib import Path

APP = 'oms-google-review-review-app-1'
DB = 'oms-google-review-review-db-1'
BASE = 'http://127.0.0.1:18083'


def assert_private_app(container):
    assert container['Name'] == '/' + APP
    assert set(container['NetworkSettings']['Networks']) == {'oms-google-review-private'}
    assert container['Config']['Labels']['traefik.enable'] == 'false'
    assert 'OMS_GOOGLE_REVIEW=true' in container['Config']['Env']
    assert container['NetworkSettings']['Ports']['8080/tcp'] == [
        {'HostIp': '127.0.0.1', 'HostPort': '18083'}]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--restart-review-app', action='store_true', required=True)
    parser.parse_args()

    def inspect(name):
        assert name in (APP, DB)
        return json.loads(subprocess.check_output(['docker', 'inspect', name], text=True))[0]

    app_before, db_before = inspect(APP), inspect(DB)
    assert_private_app(app_before)
    assert set(db_before['NetworkSettings']['Networks']) == {'oms-google-review-private'}
    credentials_path = Path('/docker/oms-google-review/review-admin.private.json')
    assert credentials_path.stat().st_mode & 0o077 == 0
    credentials = json.loads(credentials_path.read_text())
    token = None
    session_cookie = None

    def request(path, payload=None, *, cookie_only=False):
        assert path.startswith('/api/v1/')
        headers = {'Content-Type': 'application/json', 'Origin': 'https://review.ua-oms.com'}
        if cookie_only:
            headers['Cookie'] = session_cookie
        elif token:
            headers['Authorization'] = 'Bearer ' + token
        data = json.dumps(payload).encode() if payload is not None else None
        with urllib.request.urlopen(urllib.request.Request(BASE + path, data=data, headers=headers), timeout=15) as response:
            assert response.status == 200
            return json.load(response), response.headers

    login, headers = request('/api/v1/auth/login', {
        'username': credentials['username'], 'password': credentials['password']})
    token = login['accessToken']
    session_cookie = next(cookie.split(';', 1)[0] for cookie in headers.get_all('Set-Cookie', [])
                          if cookie.startswith('__Host-oms_session='))
    paths = ['/api/v1/procurements', '/api/v1/financials/payment-monitoring', '/api/v1/projects']
    baseline = [request(path)[0] for path in paths]
    assert len(baseline[0]) == 3 and len(baseline[1]['transactions']) == 4
    assert baseline[1]['summary']['amountPaidTotalUah'] == 21000
    request('/api/v1/auth/session', cookie_only=True)
    # The target is hardcoded and checked above. No Compose discovery, image
    # update, dependency restart or volume operation is involved.
    subprocess.run(['docker', 'restart', '--timeout', '20', APP], check=True,
                   stdout=subprocess.DEVNULL)
    deadline = time.monotonic() + 60
    while time.monotonic() < deadline:
        app_after = inspect(APP)
        if app_after['State'].get('Health', {}).get('Status') == 'healthy':
            break
        time.sleep(.5)
    else:
        raise AssertionError('Private review app did not regain healthy status in 60 seconds')
    assert_private_app(app_after)
    assert app_after['Id'] == app_before['Id'] and app_after['Image'] == app_before['Image']
    assert app_after['State']['StartedAt'] != app_before['State']['StartedAt']
    db_after = inspect(DB)
    assert db_after['Id'] == db_before['Id']
    assert db_after['State']['StartedAt'] == db_before['State']['StartedAt']
    assert [request(path)[0] for path in paths] == baseline
    request('/api/v1/auth/session')
    request('/api/v1/auth/session', cookie_only=True)
    print('PASS only the private review app restarted; its image and DB process were unchanged')
    print('PASS full projects, procurement and payment snapshots persisted, including totals and timestamps')
    print('PASS the pre-restart review bearer and signed session cookie are still accepted by the local API')
    print('Public HTTPS browser-cookie behavior and Google grants are not covered by this test.')


if __name__ == '__main__':
    main()
