const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const { chromium } = require(path.resolve(process.env.OMS_PLAYWRIGHT_PATH || 'build/date-picker-test/node_modules/playwright'));
const resources = 'composeApp/src/webMain/resources/';
const origin = 'https://public.oms.test';

(async () => {
    const browser = await chromium.launch(process.env.CHROME_BIN ? { executablePath: process.env.CHROME_BIN } : {});
    try {
        fs.mkdirSync('build/google-public-pages', { recursive: true });
        for (const width of [1366, 390]) {
            const context = await browser.newContext({ viewport: { width, height: 844 } });
            const requests = [];
            await context.route('**/*', route => {
                const url = new URL(route.request().url());
                requests.push(url.href);
                assert.equal(url.origin, origin, 'Public pages must not call Google before user action');
                const file = { '/': 'login.html', '/startup.js': 'startup.js', '/privacy.html': 'privacy.html', '/terms.html': 'terms.html' }[url.pathname];
                if (file) return route.fulfill({ contentType: file.endsWith('.js') ? 'application/javascript' : 'text/html', body: fs.readFileSync(resources + file, 'utf8') });
                return route.fulfill({ status: 204 });
            });
            const page = await context.newPage();
            await page.goto(origin);
            await page.getByRole('heading', { name: 'OMS', exact: true }).waitFor();
            assert.ok(await page.locator('#about-summary').isVisible());
            assert.ok(await page.locator('#about-drive').isVisible());
            assert.equal(await page.locator('#oms-startup-status').isHidden(), true);
            await page.locator('#language').click();
            assert.match(await page.locator('#about-summary').innerText(), /Online monitoring/);
            assert.match(await page.locator('#about-drive').innerText(), /Google is not used to sign into OMS/);
            assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true);
            if (width < 900) {
                const language = await page.locator('#language').boundingBox();
                const card = await page.locator('.card').boundingBox();
                assert.ok(language.y + language.height <= card.y, 'Language control must not overlap login contents');
            }
            await page.screenshot({ path: `build/google-public-pages/home-${width}.png`, fullPage: true });
            const popup = context.waitForEvent('page');
            await page.getByRole('link', { name: 'Privacy Policy', exact: true }).click();
            const policy = await popup;
            await policy.waitForLoadState();
            assert.equal(policy.url(), origin + '/privacy.html');
            await policy.getByRole('link', { name: 'English', exact: true }).click();
            await policy.getByRole('heading', { name: 'Data protection', exact: true }).waitFor();
            await policy.screenshot({ path: `build/google-public-pages/privacy-${width}.png`, fullPage: true });
            assert.equal(requests.some(url => url.includes('/auth/')), false);
            await context.close();
        }
        console.log('PASS public OMS: UA/EN purpose, exact policy link, desktop/mobile, no Google/auth calls before consent');
    } finally { await browser.close(); }
})().catch(error => { console.error(error); process.exitCode = 1; });
