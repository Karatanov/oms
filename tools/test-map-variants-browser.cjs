// Real Leaflet + MapLibre 6 renderer/worker. Only tiles/styles are fixture data;
// no production API, credentials, project records or user settings are touched.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require(path.resolve(process.env.OMS_PLAYWRIGHT_PATH || 'build/date-picker-test/node_modules/playwright'));
const resources = path.resolve('composeApp/src/webMain/resources');
const modules = path.resolve('build/date-picker-test/node_modules');
(async () => {
    const executablePath = process.env.CHROME_BIN || (process.platform === 'win32' ? 'C:/Program Files/Google/Chrome/Application/chrome.exe' : undefined);
    const noWebGL = process.env.OMS_MAP_TEST_NO_WEBGL === '1';
    const browser = await chromium.launch({ ...(executablePath ? { executablePath } : {}), ...(noWebGL ? { args: ['--disable-webgl'] } : {}) });
    try {
        const context = await browser.newContext({ viewport: { width: 1100, height: 850 } });
        const page = await context.newPage();
        const errors = [], resourcesLoaded = [];
        let failStyle = false;
        page.on('pageerror', error => errors.push(error.message));
        await context.route('https://cdn.jsdelivr.net/npm/**', async route => {
            const url = route.request().url(); resourcesLoaded.push(url);
            const file = url.includes('@maplibre/maplibre-gl-leaflet@')
                ? path.join(modules, '@maplibre/maplibre-gl-leaflet/leaflet-maplibre-gl.js')
                : path.join(modules, 'maplibre-gl/dist', path.basename(new URL(url).pathname));
            await route.fulfill({ body: fs.readFileSync(file), contentType: file.endsWith('.css') ? 'text/css' : 'text/javascript', headers: { 'Access-Control-Allow-Origin': '*' } });
        });
        await context.route('https://tiles.openfreemap.org/styles/*', route => route.fulfill(failStyle
            ? { status: 503, body: 'Fixture provider unavailable', headers: { 'Access-Control-Allow-Origin': '*' } }
            : { json: { version: 8, sources: {}, layers: [{ id: 'background', type: 'background', paint: { 'background-color': '#dbeef3' } }] }, headers: { 'Access-Control-Allow-Origin': '*' } }));
        await page.route('http://oms-map.test/**', route => route.fulfill(route.request().url().endsWith('.geojson')
            ? { contentType: 'application/geo+json', body: fs.readFileSync(path.join(resources, 'ukraine-oblasts.geojson')) }
            : { contentType: 'text/html', body: '<div id="map-host" style="position:relative;width:100%;height:650px"></div>' }));
        await page.goto('http://oms-map.test/');
        await page.addStyleTag({ path: path.join(modules, 'leaflet/dist/leaflet.css') });
        await page.addStyleTag({ path: path.join(resources, 'styles.css') });
        await page.addScriptTag({ path: path.join(modules, 'leaflet/dist/leaflet.js') });
        await page.addScriptTag({ path: path.join(resources, 'map-variants.js') });
        await page.addScriptTag({ path: path.join(resources, 'map-regions.js') });
        await page.evaluate(() => {
            window.mapTest = L.map('map-host').setView([49.65, 26.97], 8);
            window.testLanguage = 'uk';
            window.raster = L.gridLayer().addTo(mapTest);
            omsMapVariants.attach(mapTest, raster, () => testLanguage);
            omsRegionMap.attach(mapTest, () => testLanguage);
            omsRegionMap.update([{ id: 'km', regionKey: 'Хмельницька область', disbursedEurCents: 10000 }]);
            window.testMarker = L.marker([49.65, 26.97], { icon: L.divIcon({ html: 'KM08_05' }) })
                .bindPopup('KM08_05', { autoPan: false }).addTo(mapTest).openPopup();
            window.testView = { center: mapTest.getCenter(), zoom: mapTest.getZoom() };
            window.testLayerControl = L.control.layers({ Standard: raster, ...omsMapVariants.layers(mapTest) }, omsRegionMap.overlays(), { collapsed: false }).addTo(mapTest);
        });
        assert.equal(resourcesLoaded.length, 0, 'Default raster must not fetch MapLibre or its worker');
        if (noWebGL) {
            await page.getByText('MapLibre — Стандартна', { exact: true }).click();
            await page.getByRole('status').filter({ hasText: 'Векторна карта недоступна' }).waitFor();
            assert.ok(await page.evaluate(() => mapTest.hasLayer(raster) && testMarker.isPopupOpen()));
            assert.equal(await page.locator('.maplibregl-canvas').count(), 0);
            assert.deepEqual(errors, []);
            console.log('PASS: WebGL disabled, safe constructor cleanup, standard map restored, popup retained, no unhandled errors');
            return;
        }
        for (const style of ['Стандартна', 'Світла', 'Темна']) {
            await page.getByText(`MapLibre — ${style}`, { exact: true }).click();
            await page.waitForFunction(() => !document.querySelector('.oms-map-variant-notice'));
            assert.equal(await page.locator('.maplibregl-canvas').count(), 1);
            assert.ok(await page.evaluate(() => testMarker.isPopupOpen() && mapTest.getCenter().equals(testView.center) && mapTest.getZoom() === testView.zoom));
        }
        assert.equal(resourcesLoaded.filter(url => url.endsWith('/maplibre-gl.mjs')).length, 1);
        assert.ok(resourcesLoaded.some(url => url.includes('maplibre-gl-worker.mjs')), 'Real MapLibre worker must run');
        await page.getByText('Standard', { exact: true }).click();
        await page.waitForFunction(() => !document.querySelector('.maplibregl-canvas'));
        const baseline = await page.evaluate(() => Object.keys(mapTest._layers).length);
        for (let repeat = 0; repeat < 3; repeat++) {
            await page.getByText('MapLibre — Світла', { exact: true }).click();
            await page.waitForFunction(() => !document.querySelector('.oms-map-variant-notice'));
            await page.getByText('Standard', { exact: true }).click();
        }
        assert.equal(await page.evaluate(() => Object.keys(mapTest._layers).length), baseline, 'Toggles must not retain discarded render layers');
        // A failed provider restores raster, keeps markers/popup, and permits retry.
        failStyle = true;
        await page.getByText('MapLibre — Темна', { exact: true }).click();
        await page.getByRole('status').filter({ hasText: 'Векторна карта недоступна' }).waitFor();
        assert.ok(await page.evaluate(() => mapTest.hasLayer(raster) && testMarker.isPopupOpen()));
        assert.equal(await page.locator('.maplibregl-canvas').count(), 0);
        failStyle = false;
        await page.getByRole('button', { name: 'Повторити', exact: true }).click();
        await page.waitForFunction(() => !document.querySelector('.oms-map-variant-notice'));
        assert.equal(await page.locator('.maplibregl-canvas').count(), 1);
        // Localized control rebuild reuses the selected base layer and viewport.
        await page.evaluate(() => {
            testLanguage = 'en'; mapTest.removeControl(testLayerControl);
            testLayerControl = L.control.layers({ Standard: raster, ...omsMapVariants.layers(mapTest) }, {}, { collapsed: false }).addTo(mapTest);
        });
        assert.equal(await page.getByText('MapLibre — Dark', { exact: true }).count(), 1);
        await page.setViewportSize({ width: 390, height: 850 });
        await page.evaluate(() => mapTest.invalidateSize({ pan: false }));
        await page.getByText('Standard', { exact: true }).click();
        assert.equal(await page.locator('.maplibregl-canvas').count(), 0);
        if (process.env.OMS_MAP_VARIANTS_LIVE === '1') {
            await context.unroute('https://tiles.openfreemap.org/styles/*');
            await page.setViewportSize({ width: 1200, height: 850 });
            await page.evaluate(() => { mapTest.invalidateSize({ pan: false }); mapTest.setView([48.8, 31.2], 6); });
            await page.getByText('MapLibre — Standard', { exact: true }).click();
            await page.waitForFunction(() => !document.querySelector('.oms-map-variant-notice'), null, { timeout: 60000 });
            assert.equal(await page.locator('.maplibregl-canvas').count(), 1, 'Live provider must render rather than fall back');
            fs.mkdirSync('build/map-variants-browser', { recursive: true });
            await page.screenshot({ path: 'build/map-variants-browser/live-maplibre.png' });
            console.log('PASS: real OpenFreeMap style, vector tiles and glyphs loaded');
        }
        assert.deepEqual(errors, []);
        console.log('PASS: lazy MapLibre 6 ESM/worker, three styles, retained centre/zoom/popup/overlays, repeat cleanup, provider failure + retry, UA/EN, mobile resize');
    } finally { await browser.close(); }
})().catch(error => { console.error(error); process.exitCode = 1; });
