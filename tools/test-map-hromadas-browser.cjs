const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const { chromium } = require(path.resolve(process.env.OMS_PLAYWRIGHT_PATH || 'build/date-picker-test/node_modules/playwright'));
const resources = path.resolve('composeApp/src/webMain/resources');
(async () => {
    const executablePath = process.env.CHROME_BIN || (process.platform === 'win32' ? 'C:/Program Files/Google/Chrome/Application/chrome.exe' : undefined);
    const browser = await chromium.launch(executablePath ? { executablePath } : {});
    try {
        const page = await browser.newPage({ viewport: { width: 1100, height: 800 } });
        const errors = []; let requests = 0, fail = false, delay = 0;
        page.on('pageerror', error => errors.push(error.message));
        await page.route('http://oms-hromadas.test/**', async route => {
            if (route.request().url().endsWith('.geojson')) {
                requests++;
                const shouldFail = fail;
                if (delay) await new Promise(resolve => setTimeout(resolve, delay));
                return route.fulfill(shouldFail ? { status: 503, body: 'Fixture unavailable' }
                    : { contentType: 'application/geo+json', body: fs.readFileSync(path.join(resources, 'ukraine-hromadas.geojson')) }).catch(() => {});
            }
            return route.fulfill({ contentType: 'text/html', body: '<div id="map-host" style="position:relative;width:100%;height:650px"></div>' });
        });
        async function setup() {
            await page.goto('http://oms-hromadas.test/');
            await page.addStyleTag({ path: 'build/date-picker-test/node_modules/leaflet/dist/leaflet.css' });
            await page.addStyleTag({ path: path.join(resources, 'styles.css') });
            await page.addScriptTag({ path: 'build/date-picker-test/node_modules/leaflet/dist/leaflet.js' });
            await page.addScriptTag({ path: path.join(resources, 'map-hromadas.js') });
            await page.evaluate(() => {
                window.mapTest = L.map('map-host').setView([49.65, 26.97], 10);
                window.language = 'uk';
                window.projectMarker = L.marker([49.65, 26.97], { icon: L.divIcon({ html: 'SP' }) }).addTo(mapTest);
                omsHromadaMap.attach(mapTest, () => language);
                window.control = L.control.layers({}, omsHromadaMap.overlays(mapTest), { collapsed: false }).addTo(mapTest);
            });
        }
        const visible = () => page.waitForFunction(() => !document.querySelector('.oms-map-variant-notice') && !!mapTest.getPane('oms-hromada-boundaries').querySelector('canvas'));
        const snapshot = () => page.evaluate(() => {
            const polygons = Object.values(mapTest._layers).filter(layer => layer.feature?.properties?.code);
            return { count: polygons.length, labels: polygons.map(layer => layer.getTooltip().getContent().textContent),
                projectRetained: mapTest.hasLayer(projectMarker), zoom: mapTest.getZoom(),
                center: [mapTest.getCenter().lat, mapTest.getCenter().lng] };
        });
        await setup();
        assert.equal(requests, 0, 'No community-data request before enabling the overlay');
        await page.getByText('Межі громад', { exact: true }).click(); await visible();
        const first = await snapshot();
        assert.ok(first.count > 0 && first.count < 1775, 'Only viewport-intersecting polygons are rendered');
        assert.ok(first.labels.some(label => label.includes('Красилівська')));
        assert.deepEqual(first.center, [49.65, 26.97]); assert.equal(first.zoom, 10);
        assert.equal(first.projectRetained, true); assert.equal(requests, 1);
        for (let i = 0; i < 5; i++) {
            await page.getByText('Межі громад', { exact: true }).click();
            assert.equal((await snapshot()).count, 0);
            await page.getByText('Межі громад', { exact: true }).click(); await visible();
        }
        assert.equal(requests, 1); assert.equal((await snapshot()).count, first.count);
        await page.evaluate(() => {
            language = 'en'; mapTest.removeControl(control);
            control = L.control.layers({}, omsHromadaMap.overlays(mapTest), { collapsed: false }).addTo(mapTest);
        });
        assert.ok((await snapshot()).labels.some(label => label.includes('Krasylivska')));
        await page.setViewportSize({ width: 390, height: 800 });
        await page.evaluate(() => { mapTest.invalidateSize({ pan: false }); mapTest.setView([49.84, 24.03], 10); });
        assert.ok((await snapshot()).count > 0); assert.equal(requests, 1);
        await page.getByText('Hromada boundaries', { exact: true }).click();
        assert.equal((await snapshot()).count, 0);
        // A failed optional layer cannot block markers or poison a later retry.
        fail = true; await setup();
        await page.getByText('Межі громад', { exact: true }).click();
        await page.getByRole('button', { name: 'Повторити', exact: true }).waitFor();
        assert.equal((await snapshot()).projectRetained, true);
        fail = false;
        await page.getByRole('button', { name: 'Повторити', exact: true }).click(); await visible();
        assert.ok((await snapshot()).count > 0);
        // Switching off while a response is pending must not resurrect the layer.
        await setup(); delay = 200;
        await page.getByText('Межі громад', { exact: true }).click();
        await page.getByText('Межі громад', { exact: true }).click();
        await page.waitForTimeout(250);
        assert.equal((await snapshot()).count, 0);
        assert.equal(await page.getByRole('status').count(), 0);
        delay = 0;
        await page.getByText('Межі громад', { exact: true }).click(); await visible();
        assert.ok((await snapshot()).count > 0);
        assert.deepEqual(errors, []);
        console.log('PASS: real hromada polygons, lazy/local source, viewport rendering, labels UA/EN, retained map/project state, cached repeat toggles, mobile, failed fetch/retry and cancelled load');
    } finally { await browser.close(); }
})().catch(error => { console.error(error); process.exitCode = 1; });
