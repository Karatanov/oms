const test = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const code = fs.readFileSync('composeApp/src/webMain/resources/google-picker.js', 'utf8');

function setup(config = { required: true, accessToken: 'per-file-fixture-token', apiKey: 'browser-key', appId: '123', fileId: 'approved' }, libraryReady = true) {
    const calls = [], settings = {}, scripts = [], timers = new Map();
    let callback, timerId = 0;
    const picker = { setVisible(value) { settings.visible = value; }, dispose() { settings.disposed = true; } };
    class View { setMimeTypes(types) { settings.mimeTypes = types; return this; } }
    class Builder {
        setDeveloperKey(value) { settings.key = value; return this; }
        setAppId(value) { settings.appId = value; return this; }
        setOAuthToken(value) { settings.token = value; return this; }
        setTitle(value) { settings.title = value; return this; }
        setLocale(value) { settings.locale = value; return this; }
        addView() { return this; }
        setCallback(value) { callback = value; return this; }
        build() { return picker; }
    }
    const google = { picker: { View, PickerBuilder: Builder, ViewId: { DOCS: 'docs' },
        Action: { PICKED: 'picked', CANCEL: 'cancel' }, Response: { DOCUMENTS: 'docs' }, Document: { ID: 'id' } } };
    const context = vm.createContext({ AbortController,
        window: libraryReady ? { google } : {}, google,
        setTimeout(fn, ms) { const id = ++timerId; timers.set(id, { fn, ms }); return id; },
        clearTimeout(id) { timers.delete(id); },
        localStorage: { setItem() { throw Error('Google token must not be persisted'); } },
        sessionStorage: { setItem() { throw Error('Google token must not be persisted'); } },
        document: { createElement() { return { remove() {} }; }, head: { appendChild(script) { scripts.push(script); } } },
        omsApiUrl: path => '/api/v1' + path,
        omsAuthenticatedFetch: async (url, options) => {
            calls.push({ url, options });
            return { ok: true, json: async () => ({ ...config }) };
        }
    });
    vm.runInContext(code, context);
    return { calls, settings, scripts, timers, context,
        select: (english = true) => context.window.omsSelectGoogleWorkbook('bound-ticket', english),
        callback: data => callback(data) };
}
const tick = () => new Promise(resolve => setImmediate(resolve));

test('source help keeps production default and uses explicit review workbook links', () => {
    const app = setup();
    assert.match(app.context.window.omsGoogleWorkbookUrl('procurement'), /1tN1kbjw94g3zHKLRNDjgryuBXbYWuk2j/);
    app.context.window.omsReviewSources = { procurement: 'synthetic-procurement-12345' };
    assert.equal(app.context.window.omsGoogleWorkbookUrl('procurement'), 'https://docs.google.com/spreadsheets/d/synthetic-procurement-12345/edit');
    assert.equal(app.context.window.omsGoogleWorkbookUrl('unknown'), '');
});

test('direct mode never exposes a token or loads Google Picker', async () => {
    const app = setup({ required: false }, false);
    assert.equal(await app.select(), null);
    assert.equal(app.scripts.length, 0);
    assert.equal(app.calls[0].url, '/api/v1/auth/google/picker');
    assert.deepEqual(JSON.parse(app.calls[0].options.body), { ticket: 'bound-ticket' });
    assert.equal(app.timers.size, 0);
});

test('per-file selection uses the official SDK, workbook MIME types and returns only an approved ID', async () => {
    const app = setup();
    const selected = app.select(); await tick();
    assert.equal(app.settings.token, 'per-file-fixture-token');
    assert.match(app.settings.mimeTypes, /spreadsheet/);
    app.callback({ action: 'picked', docs: [{ id: 'approved' }] });
    assert.equal(await selected, 'approved');
    assert.equal(app.settings.visible, false);
    assert.equal(app.settings.disposed, true);
    assert.equal(app.timers.size, 0);
});

for (const english of [false, true]) {
    test(`cancel and wrong workbook do not produce an import ID (${english ? 'EN' : 'UA'})`, async () => {
        const app = setup();
        const cancelled = app.select(english); await tick();
        app.callback({ action: 'cancel' });
        await assert.rejects(cancelled, english ? /cancelled/ : /скасовано/);
        const wrong = app.select(english); await tick();
        app.callback({ action: 'picked', docs: [{ id: 'unapproved' }] });
        await assert.rejects(wrong, english ? /approved workbook/ : /затверджену книгу/);
        assert.equal(app.settings.locale, english ? 'en' : 'uk');
        assert.equal(app.calls.length, 2, 'only configuration reads, never an import');
        assert.equal(app.timers.size, 0);
    });
}

test('unavailable Google library can be retried without retaining a failed load promise', async () => {
    const app = setup(undefined, false);
    for (let attempt = 0; attempt < 2; attempt++) {
        const selection = app.select(); await tick();
        assert.equal(app.scripts.length, attempt + 1);
        assert.equal(app.scripts[attempt].src, 'https://apis.google.com/js/api.js');
        app.scripts[attempt].onerror();
        await assert.rejects(selection, /Could not load Google Picker/);
    }
    assert.equal(app.timers.size, 0);
});

test('expired selection closes its UI and does not leave pending timers', async () => {
    const app = setup();
    const selection = app.select(); await tick();
    [...app.timers.values()].find(timer => timer.ms === 600000).fn();
    await assert.rejects(selection, /expired/);
    assert.equal(app.settings.visible, false);
    assert.equal(app.timers.size, 0);
});

test('server configuration errors never initialize the picker', async () => {
    const app = setup({ required: true, accessToken: 'fixture' });
    await assert.rejects(app.select(), /not configured/);
    assert.equal(app.settings.token, undefined);
    assert.equal(app.timers.size, 0);
});
