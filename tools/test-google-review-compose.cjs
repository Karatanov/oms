const { test } = require('node:test');
const assert = require('node:assert/strict');
const { execFileSync } = require('node:child_process');
const { readFileSync } = require('node:fs');

test('review Compose resolves to isolated resources without production routing', () => {
    const env = { ...process.env, REVIEW_IMAGE_TAG: 'sha-' + 'a'.repeat(40), REVIEW_PUBLIC_ORIGIN: 'https://review.example.test',
        REVIEW_DATABASE_PASSWORD: 'fixture-only-password', REVIEW_JWT_SECRET: 'fixture-only-secret-' + 'x'.repeat(32),
        REVIEW_GOOGLE_PICKER_API_KEY: 'fixture-key', REVIEW_GOOGLE_PICKER_APP_ID: '12345',
        REVIEW_PROCUREMENT_FILE_ID: 'synthetic-procurement-id-12345', REVIEW_PAYMENTS_FILE_ID: 'synthetic-payment-id-123456789',
        REVIEW_OAUTH_CLIENT_FILE: '/tmp/fixture-oauth.json' };
    const config = JSON.parse(execFileSync('docker', ['compose', '-f', 'deploy/google-review/docker-compose.yml', 'config', '--format', 'json'],
        { encoding: 'utf8', env }));
    assert.equal(config.name, 'oms-google-review');
    const app = config.services['review-app'];
    assert.equal(app.labels['traefik.enable'], 'false');
    assert.equal(app.ports[0].host_ip, '127.0.0.1');
    assert.equal(app.ports[0].published, '18083');
    assert.deepEqual(Object.keys(app.networks), ['review-private']);
    assert.equal(config.networks['review-private'].external, undefined);
    assert.equal(app.environment.DATABASE_USER, 'oms_google_review');
    assert.match(app.environment.DATABASE_URL, /review-db:3306\/oms_google_review/);
    assert.equal(app.environment.OMS_GOOGLE_REVIEW, 'true');
    for (const field of ['PROCUREMENT_AUTO_REFRESH_ENABLED', 'SUBPROJECT_AUTO_REFRESH_ENABLED', 'PAYMENT_MONITORING_AUTO_REFRESH_ENABLED']) {
        assert.equal(app.environment[field], 'false');
    }
    assert.equal(config.services['review-db'].ports, undefined);
    assert.equal(config.volumes['review-db-data'].name, 'oms-google-review_review-db-data');
    assert.equal(app.environment.OMS_UPLOAD_DIR, '/var/lib/oms-review/uploads');
    assert.equal(app.environment.OMS_GOOGLE_DRIVE_MODE, 'picker');
    // A short-form secret mounts without '.json'. Keep the actual filename
    // aligned with the OAuth reader rather than testing env variables alone.
    const oauthSecret = app.secrets.find(secret => secret.source === 'review-oauth');
    assert.ok(oauthSecret);
    assert.equal(app.environment.OMS_GOOGLE_OAUTH_CLIENT_FILE, '/run/secrets/' + oauthSecret.target);
    assert.equal(config.secrets['review-oauth'].file, '/tmp/fixture-oauth.json');
    const httpsConfig = JSON.parse(execFileSync('docker', ['compose', '-f', 'deploy/google-review/docker-compose.yml',
        '-f', 'deploy/google-review/docker-compose.https.yml', 'config', '--format', 'json'], { encoding: 'utf8', env }));
    const publicApp = httpsConfig.services['review-app'];
    assert.equal(publicApp.labels['traefik.http.routers.oms-google-review.rule'], 'Host(`review.ua-oms.com`)');
    assert.equal(publicApp.labels['traefik.docker.network'], 'oms-google-review-private');
    assert.equal(httpsConfig.networks['review-private'].name, 'oms-google-review-private');
    assert.deepEqual(Object.keys(publicApp.networks), ['review-private']);
    assert.deepEqual(publicApp.volumes, app.volumes);
    assert.deepEqual(publicApp.secrets, app.secrets);
    assert.equal(publicApp.labels['traefik.http.routers.oms-google-review.tls.certresolver'], 'letsencrypt');
});

test('isolated review cannot seed the production payment snapshot or scheduled sources', () => {
    assert.match(readFileSync('server/src/main/kotlin/oms/urp3/service/PaymentMonitoringService.kt', 'utf8'), /if \(!Deployment.isolated\) repository.replaceAll\(bundledLoader/);
    assert.match(readFileSync('server/src/main/kotlin/oms/urp3/Application.kt', 'utf8'), /if \(Deployment.legacy && !Deployment.isolated\)/);
    assert.match(readFileSync('server/src/main/kotlin/oms/urp3/plugins/Database.kt', 'utf8'), /Deployment.isolated -> "classpath:db\/isolated"/);
});
