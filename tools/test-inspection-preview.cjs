const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const source = fs.readFileSync('composeApp/src/webMain/resources/auth.js', 'utf8');
function fixture(language = 'en', blocked = false) {
    const requests = [], alerts = [], revoked = [], timers = new Map(), intervals = new Map(), removedKeys = [];
    let timerId = 0, workbook = 0, assigned = '', preview = '';
    const viewer = { opener: {}, closed: false, document: { body: {} },
        sessionStorage: { removeItem: key => removedKeys.push(key) },
        location: { replace: url => { preview = url; } }, close() { this.closed = true; } };
    const sandbox = {
        Headers, Blob, AbortController, Error, Event, encodeURIComponent,
        URL: class extends URL { static createObjectURL() { return 'blob:protected-pdf'; } static revokeObjectURL(url) { revoked.push(url); } },
        location: { href: 'https://oms.test/app.html', assign: url => { assigned = url; } },
        omsLanguage: language, omsApiUrl: suffix => 'https://oms.test/api/v1' + suffix,
        sessionStorage: { getItem: () => '', setItem() {}, removeItem() {} },
        open: () => blocked ? null : viewer,
        setTimeout: (fn, ms) => { const id = ++timerId; timers.set(id, { fn, ms }); return id; }, clearTimeout: id => timers.delete(id),
        setInterval: fn => { const id = ++timerId; intervals.set(id, fn); return id; }, clearInterval: id => intervals.delete(id),
        alert: message => alerts.push(message),
        fetch: (url, options) => new Promise((resolve, reject) => {
            requests.push({ url, options, resolve, reject });
            options.signal?.addEventListener('abort', () => reject(new Error('aborted')), { once: true });
        })
    };
    sandbox.window = sandbox;
    vm.runInNewContext(source, sandbox);
    sandbox.setOmsAccessToken('secret-test-token');
    return { sandbox, viewer, requests, alerts, timers, intervals, revoked, removedKeys,
        open: () => sandbox.openOmsInspectionPreview('report-id', () => workbook++),
        workbook: () => workbook, assigned: () => assigned, preview: () => preview };
}
const flush = () => new Promise(resolve => setImmediate(resolve));
const info = name => ({ ok: true, json: async () => ({ fileName: name }) });
const pdf = text => ({ ok: true, blob: async () => new Blob([text || '%PDF-1.4\nfixture'], { type: 'application/pdf' }) });
test('PDF opens directly, preserves the OMS route, never exposes the bearer token in its URL', async () => {
    const f = fixture(), pending = f.open();
    assert.equal(f.viewer.opener, null);
    assert.deepEqual(f.removedKeys, ['oms.accessToken']);
    f.requests[0].resolve(info('KM08_03_Spot Check.pdf')); await flush();
    f.requests[1].resolve(pdf()); await pending;
    assert.equal(f.preview(), 'blob:protected-pdf');
    assert.equal(f.workbook(), 0);
    assert.equal(f.assigned(), '');
    for (const request of f.requests) {
        assert.equal(request.options.headers.get('Authorization'), 'Bearer secret-test-token');
        assert.ok(!request.url.includes('secret-test-token'));
    }
    assert.ok(f.requests[1].url.endsWith('/source-file'));
    assert.equal(f.timers.size, 0);
    assert.equal(f.revoked.length, 0, 'Do not expire a PDF while later pages may still be read');
    f.viewer.close(); [...f.intervals.values()][0]();
    assert.deepEqual(f.revoked, ['blob:protected-pdf']);
    assert.equal(f.intervals.size, 0);
});
test('XLS/XLSX still open the existing read-only SIR page, not the native PDF viewer', async () => {
    for (const extension of ['xls', 'XLSX']) {
        const f = fixture(), pending = f.open();
        f.requests[0].resolve(info('SIR.' + extension)); await pending;
        assert.equal(f.workbook(), 1); assert.equal(f.viewer.closed, true);
        assert.equal(f.requests.length, 1); assert.equal(f.preview(), '');
    }
});
test('a blocked pop-up opens the PDF in the current tab', async () => {
    const f = fixture('uk', true), pending = f.open();
    f.requests[0].resolve(info('report.pdf')); await flush();
    f.requests[1].resolve(pdf()); await pending;
    assert.equal(f.assigned(), 'blob:protected-pdf'); assert.equal(f.alerts.length, 0);
});
test('failed authentication and invalid responses show a localized error without raw exceptions', async () => {
    for (const language of ['uk', 'en']) {
        const f = fixture(language), pending = f.open();
        f.requests[0].resolve({ ok: false, status: 401 }); await pending;
        assert.equal(f.viewer.closed, true); assert.equal(f.workbook(), 0);
        assert.match(f.alerts[0], language === 'en' ? /Could not open.*retry/ : /Не вдалося відкрити.*повторіть/);
    }
    const f = fixture(), pending = f.open();
    f.requests[0].resolve(info('report.pdf')); await flush();
    f.requests[1].resolve(pdf('<html>Proxy error</html>')); await pending;
    assert.equal(f.preview(), ''); assert.equal(f.alerts.length, 1);
});
test('a stalled API request has a deadline and a closed viewer does not fetch the PDF', async () => {
    const f = fixture(), pending = f.open();
    const timeout = [...f.timers.values()].find(timer => timer.ms === 300000);
    assert.ok(timeout); timeout.fn(); await pending;
    assert.equal(f.viewer.closed, true); assert.equal(f.timers.size, 0); assert.equal(f.alerts.length, 1);
    const closed = fixture(), abandoned = closed.open();
    closed.viewer.close(); closed.requests[0].resolve(info('report.pdf')); await abandoned;
    assert.equal(closed.requests.length, 1); assert.equal(closed.alerts.length, 0);
});
test('payment monitoring PDF export shares the header row and retains its filter payload', () => {
    const financial = fs.readFileSync('composeApp/src/webMain/kotlin/oms/screens/FinancialScreen.kt', 'utf8');
    const start = financial.indexOf('ExpandableTableText(paymentMonitoringTitle(context, projects, codeQuery)');
    const header = financial.slice(start, financial.indexOf('message?.let', start));
    assert.match(header, /paymentMonitoringPdfExportUrl/);
    assert.doesNotMatch(header, /FlowRow/);
    assert.ok(header.indexOf('paymentMonitoringPdfExportUrl') < header.indexOf('KeyboardArrowUp'));
    assert.match(header, /selectedCodes = scopedItems\.map \{ it\.code \}/);
    assert.match(header, /month = context\.month, year = context\.year, purpose = context\.purpose/);
});
