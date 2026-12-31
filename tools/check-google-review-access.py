"""Exercise review-only OAuth rejection paths without contacting Google or importing data.

Run on the VPS with python3. Credentials are read from a root-only review file;
tokens, cookies, state values and authorization URLs are never printed or saved.
"""
import json
import re
import secrets
import subprocess
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

ROOT = Path('/docker/oms-google-review')
BASE = 'http://127.0.0.1:18083'
ORIGIN = 'https://review.ua-oms.com'


def main():
    container = json.loads(subprocess.check_output(
        ['docker', 'inspect', 'oms-google-review-review-app-1'], text=True))[0]
    assert set(container['NetworkSettings']['Networks']) == {'oms-google-review-private'}
    assert container['Config']['Labels']['traefik.enable'] == 'false'
    assert 'OMS_GOOGLE_REVIEW=true' in container['Config']['Env']
    assert container['NetworkSettings']['Ports']['8080/tcp'] == [
        {'HostIp': '127.0.0.1', 'HostPort': '18083'}]
    credentials_path = ROOT / 'review-admin.private.json'
    assert credentials_path.stat().st_mode & 0o077 == 0
    credentials = json.loads(credentials_path.read_text())
    token = None

    def request(path, payload=None, *, cookie=None, origin=ORIGIN, bearer=True):
        assert path.startswith('/api/v1/')
        headers = {'Origin': origin, 'Content-Type': 'application/json'}
        if bearer and token:
            headers['Authorization'] = 'Bearer ' + token
        if cookie:
            headers['Cookie'] = cookie
        data = json.dumps(payload).encode() if payload is not None else None
        try:
            response = urllib.request.urlopen(
                urllib.request.Request(BASE + path, data=data, headers=headers), timeout=15)
        except urllib.error.HTTPError as error:
            response = error
        body = response.read().decode()
        return response.status, json.loads(body) if 'json' in response.headers.get('Content-Type', '') else body, response.headers

    status, login, _ = request('/api/v1/auth/login', {
        'username': credentials['username'], 'password': credentials['password']}, bearer=False)
    assert status == 200
    token = login['accessToken']
    baseline = [request(path)[:2] for path in (
        '/api/v1/procurements', '/api/v1/financials/payment-monitoring')]
    assert all(status == 200 for status, _ in baseline)

    def callback(state, cookie=None, *, bearer=True):
        query = urllib.parse.urlencode({'state': state, 'error': 'access_denied'})
        status, html, headers = request('/api/v1/auth/google/callback?' + query, cookie=cookie, bearer=bearer)
        if bearer:
            assert status == 200 and 'Google connection was cancelled, expired or failed.' in html
            assert 'ticket:""' in html
            assert 'accessToken' not in html and 'client_secret' not in html
            assert headers['Cache-Control'] == 'no-store'
            policies = [policy.strip() for value in headers.get_all('Referrer-Policy', [])
                        for policy in value.split(',')]
            assert policies and policies[-1] == 'no-referrer'
            csp = headers['Content-Security-Policy']
            assert "default-src 'none'" in csp and "frame-ancestors 'none'" in csp
            assert re.search(r"script-src 'nonce-[A-Za-z0-9_-]+'", csp)
            assert "history.replaceState(null,'',location.pathname)" in html
        return status

    assert callback('not-a-real-state', bearer=False) == 401
    callback('not-a-real-state')
    for source in ('procurement', 'payments'):
        status, start, headers = request('/api/v1/auth/google/start?source=' + source, {})
        assert status == 200
        query = urllib.parse.parse_qs(urllib.parse.urlparse(start['url']).query)
        assert query['scope'] == ['https://www.googleapis.com/auth/drive.file']
        assert query['code_challenge_method'] == ['S256']
        state = query['state'][0]
        # Inspect the named cookie and flags without Python's rejection of
        # Ktor's non-standard encoding extension. Never log the cookie value.
        raw_cookie = next(value for value in headers.get_all('Set-Cookie', [])
                          if value.startswith('oms_google_browser='))
        parts = raw_cookie.split(';')
        expected_cookie = parts[0]
        assert re.fullmatch(r'oms_google_browser=[A-Za-z0-9_-]{43}', expected_cookie)
        flags = {part.strip().lower() for part in parts[1:]}
        assert {'secure', 'httponly', 'samesite=lax'} <= flags
        wrong_cookie = 'oms_google_browser=' + secrets.token_urlsafe(32)
        # All callbacks are explicit cancellations. No code is exchanged with Google.
        callback(state, wrong_cookie)
        callback(state)
        callback(state, expected_cookie)
        callback(state, expected_cookie)
        print('PASS', source + ': wrong/missing browser cookie, cancellation and replay yield no import ticket')

    for path, payload in (
        ('/api/v1/auth/google/picker', {'ticket': 'invalid-test-ticket'}),
        ('/api/v1/procurements/refresh/google', {'ticket': 'invalid-test-ticket', 'selectedFileId': 'wrong-file'}),
        ('/api/v1/financials/payment-monitoring/refresh/google', {'ticket': 'invalid-test-ticket', 'selectedFileId': 'wrong-file'}),
    ):
        status, error, headers = request(path, payload)
        assert status == 400, (path, status)
        assert isinstance(error, dict) and 'error' in error
        assert not any(name in error for name in ('accessToken', 'apiKey', 'client_secret'))
    print('PASS invalid Picker/import tickets expose no credentials and never start replacement')
    assert request('/api/v1/auth/google/start', {}, origin='https://ua-oms.com')[0] in (400, 403)
    assert request('/api/v1/auth/google/start', {}, origin='https://karatanov.github.io')[0] in (400, 403)
    original = token
    pieces = token.split('.')
    pieces[2] = ('A' if pieces[2][0] != 'A' else 'B') + pieces[2][1:]
    token = '.'.join(pieces)
    assert request('/api/v1/auth/session')[0] == 401
    token = original
    print('PASS non-review origins and invalid review JWT signature are rejected locally')
    after = [request(path)[:2] for path in (
        '/api/v1/procurements', '/api/v1/financials/payment-monitoring')]
    assert after == baseline
    print('PASS both complete registers and payment totals/timestamps remain unchanged')
    print('No Google consent, token exchange, real grant expiry or public HTTPS was tested.')


if __name__ == '__main__':
    main()
