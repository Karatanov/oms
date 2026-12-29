const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const { chromium } = require(path.resolve(process.env.OMS_PLAYWRIGHT_PATH || 'build/date-picker-test/node_modules/playwright'));

const origin = 'https://startup-retry.oms.test';
const startup = fs.readFileSync('composeApp/src/webMain/resources/startup.js', 'utf8');
const auth = fs.readFileSync('composeApp/src/webMain/resources/auth.js', 'utf8');
const login = fs.readFileSync('composeApp/src/webMain/resources/login.html', 'utf8')
  .replace(/<script src="startup\.js[^>]*><\/script>/, `<script>${startup}</script>`);
const app = fs.readFileSync('composeApp/src/webMain/resources/index.html', 'utf8')
  .replaceAll('__OMS_WASM_ASSET__', 'fixture.wasm')
  .replace(/<script src="auth\.js[^>]*><\/script>/, `<script>${auth}</script>`)
  .replace(/<script src="startup\.js[^>]*><\/script>/, `<script>${startup}</script>`);

(async () => {
  const browser = await chromium.launch({
    executablePath: process.env.OMS_CHROMIUM_EXECUTABLE || undefined
  });
  try {
    const page = await browser.newPage();
    let firstBundle = true;
    let retriedBundleUrl = '';
    const rendererRequests = [];
    let serveLoginAtAppUrl = false;
    await page.addInitScript(() => sessionStorage.setItem('oms.startup', JSON.stringify({
      active: true, startedAt: Date.now(), progress: 93, locale: 'uk'
    })));
    await page.route(`${origin}/**`, route => {
      const url = new URL(route.request().url());
      if (url.pathname === '/styles.css') return route.fulfill({ path: 'composeApp/src/webMain/resources/styles.css', contentType: 'text/css' });
      if (url.pathname === '/') return route.fulfill({ contentType: 'text/html', body: login });
      if (url.pathname === '/app.html') return route.fulfill({ contentType: 'text/html', body: serveLoginAtAppUrl ? login : app });
      if (url.pathname === '/assets-manifest.json') return route.fulfill({ contentType: 'application/json', body: JSON.stringify({
        assets: [{ url: 'composeApp.js', bytes: 16 }]
      }) });
      if (url.pathname === '/fixture.wasm') {
        rendererRequests.push(url.searchParams.get('omsRetry'));
        // The canonical URL stays broken even after a reload fetch.
        return route.fulfill({ contentType: 'application/wasm', body: url.searchParams.has('omsRetry')
          ? Buffer.from([0, 97, 115, 109, 1, 0, 0, 0]) : Buffer.from('stale') });
      }
      if (url.pathname === '/composeApp.js') {
        if (firstBundle) {
          firstBundle = false;
          return route.fulfill({ contentType: 'application/javascript', body: 'throw new Error("fixture startup failure")' });
        }
        retriedBundleUrl = route.request().url();
        return route.fulfill({ contentType: 'application/javascript', body: `
          WebAssembly.instantiateStreaming(fetch(new URL('fixture.wasm', document.baseURI).href))
            .then(() => window.completeOmsStartup());
        ` });
      }
      return route.fulfill({ status: 204 });
    });

    await page.goto(`${origin}/app.html#dashboard`);
    await page.getByRole('button', { name: 'Повторити' }).waitFor();
    // An earlier error/timeout is not proof that Compose will never finish.
    // Its explicit ready signal must recover without requiring a hard reload.
    await page.evaluate(() => finishOmsStartup());
    await page.waitForFunction(() => !document.querySelector('#oms-loading-overlay.visible'));
    assert.equal(await page.locator('#oms-startup-percent').textContent(), '100%');
    assert.equal(await page.locator('#oms-startup-retry').isHidden(), true);
    firstBundle = true;
    await page.reload();
    await page.getByRole('button', { name: 'Повторити' }).waitFor();
    rendererRequests.length = 0;
    await page.getByRole('button', { name: 'Повторити' }).click();
    await page.waitForFunction(() => !document.querySelector('#oms-loading-overlay.visible') && document.querySelector('#oms-startup-percent')?.textContent === '100%', null, { timeout: 5000 });
    await page.waitForFunction(() => !document.querySelector('#oms-loading-overlay.visible'));
    assert.match(retriedBundleUrl, /composeApp\.js\?omsRetry=\d+/, 'retry must execute a cache-busting bundle URL');
    const nonce = new URL(retriedBundleUrl).searchParams.get('omsRetry');
    assert.deepEqual(rendererRequests, [nonce], 'retry must use the fresh renderer once, including preload');
    assert.equal(new URL(page.url()).searchParams.has('startupRetry'), false);
    assert.equal(new URL(page.url()).hash, '#dashboard', 'retry preserves the requested route');

    // Recovery must not depend on the very JavaScript runtime that failed.
    firstBundle = true;
    await page.reload();
    await page.getByRole('button', { name: 'Повторити' }).waitFor();
    await page.evaluate(() => { delete window.retryOmsStartup; });
    await page.getByRole('button', { name: 'Повторити' }).click();
    await page.waitForFunction(() => !document.querySelector('#oms-loading-overlay.visible'), null, { timeout: 5000 });
    assert.equal(new URL(page.url()).hash, '#dashboard');

    firstBundle = true;
    await page.reload();
    await page.getByRole('button', { name: 'Повторити' }).waitFor();
    await page.evaluate(() => {
      Storage.prototype.setItem = () => { throw new DOMException('Storage unavailable', 'QuotaExceededError'); };
      window.retryOmsStartup();
    });
    await page.waitForFunction(() => !document.querySelector('#oms-loading-overlay.visible'), null, { timeout: 5000 });

    // An expired server session responds to /app.html with login.html while
    // retaining the /app.html URL. A stale hand-off must not cover that form.
    serveLoginAtAppUrl = true;
    await page.goto(`${origin}/app.html`);
    assert.equal(await page.locator('#oms-startup-status').isHidden(), true, 'login must clear a stale startup hand-off');
    assert.equal(await page.evaluate(() => sessionStorage.getItem('oms.startup')), null, 'stale startup state must be removed on login');

    // Private/managed browsers may deny storage for the whole document, not
    // just exhaust its quota at the instant the recovery control is clicked.
    await page.evaluate(() => window.omsWarmApplicationAssets());
    serveLoginAtAppUrl = false;
    firstBundle = true;
    await page.addInitScript(() => {
      for (const method of ['getItem', 'setItem', 'removeItem']) {
        Storage.prototype[method] = () => { throw new DOMException('Storage blocked', 'SecurityError'); };
      }
    });
    await page.goto(`${origin}/app.html?storageTest=1#financial`);
    await page.getByRole('button', { name: 'Повторити' }).waitFor();
    await page.getByRole('button', { name: 'Повторити' }).focus();
    await page.keyboard.press('Enter');
    await page.waitForFunction(() => !document.querySelector('#oms-loading-overlay.visible'), null, { timeout: 5000 });
    assert.equal(new URL(page.url()).hash, '#financial');
    console.log('PASS startup retry: fresh JS/WASM, route preserved, missing handler, blocked storage, keyboard activation and late readiness');
  } finally {
    await browser.close();
  }
})().catch(error => { console.error(error); process.exitCode = 1; });
