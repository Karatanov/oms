const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const { chromium } = require(path.resolve(process.env.OMS_PLAYWRIGHT_PATH || 'build/date-picker-test/node_modules/playwright'));

const login = fs.readFileSync('composeApp/src/webMain/resources/login.html', 'utf8');
const startup = fs.readFileSync('composeApp/src/webMain/resources/startup.js', 'utf8');

(async () => {
  const browser = await chromium.launch();
  try {
    for (const deployment of [
      { origin: 'https://ua-oms.com', entry: '/', app: 'https://ua-oms.com/app.html', api: 'https://ua-oms.com/api/v1' },
      { origin: 'https://karatanov.github.io', entry: '/oms/', app: 'https://karatanov.github.io/oms/app.html', api: 'https://ua-oms.com/api/v1' }
    ]) {
      const context = await browser.newContext();
      const page = await context.newPage();
      const entry = deployment.origin + deployment.entry;
      const requests = [];
      let expiredSession = false;
      let expiredAppRequests = 0;
      let loginStatus = 200;
      let networkFailure = false;
      page.on('request', request => requests.push(request.url()));
      await context.route(`${deployment.origin}/**`, route => {
        const pathname = new URL(route.request().url()).pathname;
        if (pathname === '/' || pathname === '/oms/') return route.fulfill({ contentType: 'text/html', body: login.replace(/<script src="startup\.js[^>]*><\/script>/, `<script>${startup}</script>`) });
        if (pathname.endsWith('/app.html')) {
          if (expiredSession) {
            expiredAppRequests++;
            return route.fulfill({ contentType: 'text/html', body: expiredAppRequests === 1
              ? login.replace(/<script src="startup\.js[^>]*><\/script>/, `<script>${startup}</script>`)
              : '<title>Unexpected repeat navigation</title><form id="login-form"></form>' });
          }
          return route.fulfill({ contentType: 'text/html', body: '<title>App fixture</title>' });
        }
        if (pathname.endsWith('/privacy.html') || pathname.endsWith('/terms.html')) return route.fulfill({
          contentType: 'text/html', body: '<title>Legal page fixture</title><section id="en">English</section>'
        });
        if (pathname.endsWith('/assets-manifest.json')) return route.fulfill({ contentType: 'application/json', body: JSON.stringify({ assets: [{ url: 'composeApp.fixture.js', bytes: 8 }, { url: 'fixture.wasm', bytes: 8 }] }) });
        if (pathname.endsWith('/composeApp.fixture.js') || pathname.endsWith('/fixture.wasm')) return route.fulfill({ body: '12345678' });
        return route.fulfill({ status: 404 });
      });
      await context.route(`${deployment.api}/auth/login`, route => networkFailure ? route.abort('failed') : route.fulfill({
        status: loginStatus,
        contentType: 'application/json',
        headers: { 'Access-Control-Allow-Origin': deployment.origin, 'Access-Control-Allow-Credentials': 'true' },
        body: JSON.stringify(loginStatus === 200 ? { browserBearerSupported: true, accessToken: 'fixture-token' }
          : { message: 'internal-backend-details-must-not-be-displayed' })
      }));
      await context.route(`${deployment.api}/auth/guest`, route => route.fulfill({
        status: 503, contentType: 'application/json', body: '{}',
        headers: { 'Access-Control-Allow-Origin': deployment.origin, 'Access-Control-Allow-Credentials': 'true' }
      }));
      await page.goto(entry);
      await page.locator('#login-form').waitFor();
      for (const viewport of [{ width: 1366, height: 768 }, { width: 390, height: 844 }]) {
        await page.setViewportSize(viewport);
        const privacy = page.getByRole('link', { name: 'Політика конфіденційності', exact: true });
        const bounds = await privacy.boundingBox();
        assert.ok(bounds && bounds.y >= 0 && bounds.y + bounds.height <= viewport.height,
          'Privacy policy must be visible near the form heading without scrolling');
        await privacy.click({ trial: true });
      }
      await page.locator('#language').click();
      const privacy = page.getByRole('link', { name: 'Privacy Policy', exact: true });
      assert.equal(await privacy.getAttribute('href'), 'privacy.html#en');
      assert.equal(await page.getByRole('link', { name: 'Terms of Use', exact: true }).getAttribute('href'), 'terms.html#en');
      const [policyPage] = await Promise.all([context.waitForEvent('page'), privacy.click()]);
      await policyPage.waitForLoadState();
      assert.equal(policyPage.url(), deployment.origin + deployment.entry + 'privacy.html#en');
      await policyPage.close();
      await page.locator('#language').click();
      await page.waitForFunction(() => performance.getEntriesByType('resource').some(entry =>
        /assets-manifest\.json|composeApp\.fixture\.js|fixture\.wasm/.test(entry.name)
      ));
      assert.equal(await page.locator('#oms-startup-status').isHidden(), true,
        'background warm-up must not cover or disable the login form');
      await page.locator('#username').fill('fixture');
      await page.locator('#password').fill('fixture');
      for (const english of [false, true]) {
        if (english) await page.locator('#language').click();
        await page.getByRole('button', { name: english ? 'Show password' : 'Показати пароль', exact: true }).click();
        await page.getByRole('button', { name: english ? 'Hide password' : 'Сховати пароль', exact: true }).click();
        await page.locator('#forgot').click();
        assert.match(await page.locator('#error').textContent(), english ? /Contact your administrator/ : /Зверніться до адміністратора/);
        for (const [status, message] of [
          [401, english ? /Invalid username or password/ : /Неправильний логін або пароль/],
          [423, english ? /temporarily locked/ : /тимчасово заблоковано/],
          [503, english ? /Sign-in is unavailable/ : /Вхід недоступний/],
        ]) {
          loginStatus = status;
          await page.locator('#submit').click();
          await page.waitForFunction(() => !document.getElementById('submit').disabled);
          assert.match(await page.locator('#error').textContent(), message);
        }
        networkFailure = true;
        await page.locator('#submit').click();
        await page.waitForFunction(() => !document.getElementById('submit').disabled);
        assert.match(await page.locator('#error').textContent(), english ? /Could not connect/ : /Не вдалося підключитися/);
        networkFailure = false;
        await page.locator('#guest').click();
        await page.waitForFunction(() => !document.getElementById('guest').disabled);
        assert.match(await page.locator('#error').textContent(), english ? /Could not start a guest session/ : /Не вдалося розпочати гостьовий сеанс/);
        assert.ok(!(await page.locator('#error').textContent()).includes('internal-backend-details'));
      }
      await page.locator('#language').click();
      loginStatus = 200;
      await Promise.all([page.waitForURL(deployment.app), page.locator('#submit').click()]);
      assert.equal(requests.includes(`${deployment.api}/auth/login`), true);
      assert.equal(await page.evaluate(() => sessionStorage.getItem('oms.accessToken')), 'fixture-token');
      assert.equal(JSON.parse(await page.evaluate(() => sessionStorage.getItem('oms.startup'))).active, true,
        'login should transfer visible startup state after authentication');
      assert.equal(requests.some(url => /composeApp\.fixture\.js/.test(url)), true,
        'login should warm the application bundle in the background');
      expiredSession = true;
      await page.goto(deployment.app + '?startupRetry=expired#dashboard');
      await page.locator('#login-form').waitFor();
      assert.equal(expiredAppRequests, 1, 'An expired session must show login without redirecting to the same retry URL');
      assert.equal(await page.locator('#oms-startup-status').isHidden(), true);
      await page.locator('#username').fill('recovered-user');
      await context.close();
      console.log(`PASS lightweight login routing: ${entry}`);
    }
  } finally {
    await browser.close();
  }
})().catch(error => { console.error(error); process.exitCode = 1; });
