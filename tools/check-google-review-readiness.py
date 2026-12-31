"""Read-only VPS preflight. Never enables routing, changes DNS or restarts services.

Exit 0: local checks and resolved address are ready for the next manual TLS step.
Exit 2: local checks passed but DNS is pending. Exit 1: a blocking check failed.
This does not certify public HTTPS, Google consent or successful Picker imports.
"""
import json
import os
import socket
import subprocess
import urllib.request
from pathlib import Path

ORIGIN = 'https://review.ua-oms.com'
EXPECTED_IP = '2.24.162.154'
ROOT = Path('/docker/oms-google-review')


def dns_state(addresses):
    values = set(addresses)
    if not values:
        return 'PENDING'
    return 'READY' if values == {EXPECTED_IP} else 'BLOCKED'


def main():
    assert os.geteuid() == 0, 'Run locally on the VPS as the authorized operator.'
    def private_file(path):
        assert path.is_file() and not path.is_symlink()
        info = path.stat()
        assert info.st_uid == 0 and info.st_mode & 0o077 == 0

    for path in (ROOT / '.env.prepared', ROOT / 'review-admin.private.json',
                 Path('/docker/review-secrets/google-oauth.json')):
        private_file(path)
    container = json.loads(subprocess.check_output(
        ['docker', 'inspect', 'oms-google-review-review-app-1'], text=True))[0]
    assert container['State']['Health']['Status'] == 'healthy'
    assert set(container['NetworkSettings']['Networks']) == {'oms-google-review-private'}
    assert container['Config']['Labels']['traefik.enable'] == 'false'
    assert container['NetworkSettings']['Ports']['8080/tcp'] == [
        {'HostIp': '127.0.0.1', 'HostPort': '18083'}]
    environment = dict(item.split('=', 1) for item in container['Config']['Env'])
    assert environment['OMS_GOOGLE_REVIEW'] == 'true'
    assert environment['OMS_GOOGLE_DRIVE_MODE'] == 'picker'
    assert environment['OMS_PUBLIC_BASE_URL'] == ORIGIN
    assert environment['OMS_GOOGLE_REDIRECT_URI'] == ORIGIN + '/api/v1/auth/google/callback'
    assert environment['DATABASE_USER'] == 'oms_google_review'
    for name in ('PROCUREMENT_AUTO_REFRESH_ENABLED', 'SUBPROJECT_AUTO_REFRESH_ENABLED',
                 'PAYMENT_MONITORING_AUTO_REFRESH_ENABLED'):
        assert environment[name] == 'false'
    assert len(environment['OMS_JWT_SECRET']) >= 32
    assert environment['OMS_GOOGLE_PICKER_API_KEY']
    assert any(mount['Source'] == '/docker/review-secrets/google-oauth.json'
               and mount['Destination'] == environment['OMS_GOOGLE_OAUTH_CLIENT_FILE']
               and not mount['RW'] for mount in container['Mounts'])
    client = json.loads(Path('/docker/review-secrets/google-oauth.json').read_text())['web']
    assert client['client_id'] == '577716690911-n4usk9qtcp91opg2f7q7piv888lcuspq.apps.googleusercontent.com'
    assert client['javascript_origins'] == [ORIGIN]
    assert client['redirect_uris'] == [ORIGIN + '/api/v1/auth/google/callback']
    assert client['client_secret']
    assert environment['OMS_GOOGLE_PICKER_APP_ID'] == client['client_id'].split('-')[0]
    assert environment['OMS_REVIEW_PROCUREMENT_FILE_ID'] == '1i83RlK0CfOsNtDeXS7-u2iUU8-yp_CxQfmgstoQyvXc'
    assert environment['OMS_REVIEW_PAYMENTS_FILE_ID'] == '1KZeOJeTYqTheJJ1S197jHBubc4DnPuVwlj-vNojesqs'
    with urllib.request.urlopen('http://127.0.0.1:18083/ready', timeout=5) as response:
        assert json.load(response)['status'] == 'READY'
    with urllib.request.urlopen('http://127.0.0.1:18083/robots.txt', timeout=5) as response:
        assert 'Disallow: /' in response.read().decode()
        assert 'noindex' in response.headers['X-Robots-Tag']
    command = ['docker', 'compose', '--env-file', '.env.prepared', '-f', 'docker-compose.yml',
               '-f', 'docker-compose.payment-xlsx-review.yml', '-f', 'docker-compose.https.yml', 'config', '--quiet']
    subprocess.run(command, cwd=ROOT, check=True, stdout=subprocess.DEVNULL)
    print('PASS local health, private credentials, matching OAuth mount, synthetic sources and isolation')
    print('PASS HTTPS Compose configuration resolves; routing remains disabled')
    try:
        addresses = [row[4][0] for row in socket.getaddrinfo('review.ua-oms.com', 443, type=socket.SOCK_STREAM)]
    except socket.gaierror:
        addresses = []
    state = dns_state(addresses)
    print('DNS:', state)
    if state == 'BLOCKED':
        print('STOP: the review name resolves to an unexpected address or unconfigured IPv6.')
        return 1
    if state == 'PENDING':
        print('Waiting for A review -> 2.24.162.154. No public route or certificate was activated.')
        return 2
    print('Resolved address matches. Public TLS and real Google tests are still required before review access.')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
