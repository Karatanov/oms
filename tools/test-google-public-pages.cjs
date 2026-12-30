const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const read = name => fs.readFileSync('composeApp/src/webMain/resources/' + name, 'utf8');

test('unauthenticated homepage describes the real application before the login form', () => {
    const page = read('login.html');
    assert.ok(page.indexOf('id="about-summary"') < page.indexOf('id="login-form"'));
    assert.match(page, /<h1>OMS<\/h1>/);
    assert.match(page, /id="privacy-link" href="privacy\.html"/);
    assert.ok(!page.includes('byId("privacy-link").href ='));
    assert.ok(page.includes('Google is not used to sign into OMS'));
    assert.ok(page.includes('manual XLSX upload remains an alternative'));
});

test('privacy describes actual and conditional scopes without asserting unsupported safeguards', () => {
    const policy = read('privacy.html');
    for (const text of ['HTTPS/TLS', 'drive.readonly', 'drive.file', 'Limited Use',
        'separate operator enablement', 'not stored in localStorage, sessionStorage or OMS links',
        'does not assert unverified encryption', 'відкликати доступ']) assert.ok(policy.includes(text), text);
    assert.ok(policy.includes('https://ua-oms.com/privacy.html'));
});

test('Picker public asset is packaged and lazily loads only the official Google SDK', () => {
    assert.match(read('index.html'), /<script src="google-picker\.js\?v=/);
    const picker = read('google-picker.js');
    assert.ok(picker.includes("https://apis.google.com/js/api.js"));
    assert.ok(picker.indexOf('if (!config.required) return null') < picker.indexOf('try { await loadPicker(); }'));
    assert.ok(!picker.includes('DocsUploadView'));
    assert.ok(!picker.includes('MULTISELECT_ENABLED'));
});
