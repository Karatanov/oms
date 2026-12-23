const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const { chromium } = require(path.resolve(process.env.OMS_PLAYWRIGHT_PATH || 'build/date-picker-test/node_modules/playwright'));
const auth = fs.readFileSync('composeApp/src/webMain/resources/auth.js', 'utf8');
// Minimal, valid one-page PDF fixture for the browser's native PDF reader.
function fixturePdf() {
    const objects = [
        '<</Type /Catalog /Pages 2 0 R>>', '<</Type /Pages /Kids [3 0 R] /Count 1>>',
        '<</Type /Page /Parent 2 0 R /MediaBox [0 0 300 200] /Contents 4 0 R>>',
        '<</Length 0>>\nstream\n\nendstream'
    ];
    let result = '%PDF-1.4\n'; const offsets = [0];
    objects.forEach((object, index) => { offsets.push(Buffer.byteLength(result)); result += `${index + 1} 0 obj\n${object}\nendobj\n`; });
    const xref = Buffer.byteLength(result);
    result += `xref\n0 5\n0000000000 65535 f \n${offsets.slice(1).map(offset => String(offset).padStart(10, '0') + ' 00000 n \n').join('')}trailer\n<</Size 5 /Root 1 0 R>>\nstartxref\n${xref}\n%%EOF\n`;
    return Buffer.from(result);
}
(async () => {
    const executablePath = process.env.CHROME_BIN || (process.platform === 'win32' ? 'C:/Program Files/Google/Chrome/Application/chrome.exe' : undefined);
    const browser = await chromium.launch(executablePath ? { executablePath } : {});
    try {
        const context = await browser.newContext(), page = await context.newPage();
        let fileName = 'KM08_03_Spot Check.pdf', status = 200;
        const requests = [], errors = [];
        page.on('pageerror', error => errors.push(error.message));
        await context.route('https://oms-preview.test/**', async route => {
            const url = route.request().url();
            if (url.includes('/api/v1/')) {
                requests.push(route.request());
                if (url.endsWith('/source-info')) {
                    await new Promise(resolve => setTimeout(resolve, 100));
                    return route.fulfill({ status, json: { fileName } });
                }
                return route.fulfill({ contentType: 'application/pdf', headers: { 'Content-Disposition': 'attachment; filename="original.pdf"' }, body: fixturePdf() });
            }
            return route.fulfill({ contentType: 'text/html', body: `<button id="view">View report</button><span id="workbook"></span><script>const omsLanguage='en';function omsApiUrl(p){return '/api/v1'+p;}</script><script>${auth}</script><script>setOmsAccessToken('fixture-token'); document.getElementById('view').onclick=()=>openOmsInspectionPreview('fixture-report',()=>document.getElementById('workbook').textContent='SIR');</script>` });
        });
        await page.goto('https://oms-preview.test/app.html#inspections');
        const popupPromise = page.waitForEvent('popup');
        await page.getByRole('button', { name: 'View report' }).click();
        const popup = await popupPromise;
        await popup.waitForURL(/^blob:/);
        assert.equal(page.url(), 'https://oms-preview.test/app.html#inspections');
        assert.equal(await page.evaluate(() => sessionStorage.getItem('oms.accessToken')), 'fixture-token');
        assert.equal(requests.length, 2);
        for (const request of requests) {
            assert.equal(request.headers().authorization, 'Bearer fixture-token');
            assert.ok(!request.url().includes('fixture-token'));
        }
        assert.equal(await page.locator('#workbook').innerText(), '');
        await popup.close();
        fileName = 'SIR.xlsx';
        const workbookPopup = page.waitForEvent('popup');
        await page.getByRole('button', { name: 'View report' }).click();
        const workbookTab = await workbookPopup;
        await page.waitForFunction(() => document.getElementById('workbook').textContent === 'SIR');
        if (!workbookTab.isClosed()) await workbookTab.waitForEvent('close');
        assert.equal(workbookTab.isClosed(), true);
        assert.equal(requests.length, 3, 'Workbook preview must not fetch PDF bytes');
        status = 401;
        const failurePopup = page.waitForEvent('popup'), dialogPromise = page.waitForEvent('dialog');
        await page.getByRole('button', { name: 'View report' }).click();
        const failureTab = await failurePopup, dialog = await dialogPromise;
        assert.match(dialog.message(), /Could not open.*retry/); await dialog.dismiss();
        if (!failureTab.isClosed()) await failureTab.waitForEvent('close');
        assert.equal(failureTab.isClosed(), true);
        assert.equal(page.url(), 'https://oms-preview.test/app.html#inspections');
        assert.deepEqual(errors, []);
        console.log('PASS: native PDF blob tab, authenticated original bytes, unchanged OMS route/token, workbook fallback and 401 handling in Chromium');
    } finally { await browser.close(); }
})().catch(error => { console.error(error); process.exitCode = 1; });
