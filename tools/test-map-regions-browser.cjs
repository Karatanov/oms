// Actual Leaflet in Chromium, with pinned local geometry and no external tiles.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require(path.resolve(process.env.OMS_PLAYWRIGHT_PATH || 'build/date-picker-test/node_modules/playwright'));
const resources = path.resolve('composeApp/src/webMain/resources');
(async () => {
    const executablePath = process.env.CHROME_BIN || (process.platform === 'win32' ? 'C:/Program Files/Google/Chrome/Application/chrome.exe' : undefined);
    const browser = await chromium.launch(executablePath ? { executablePath } : {});
    try {
        const page = await browser.newPage({ viewport: { width: 1000, height: 800 } });
        const errors = [];
        page.on('pageerror', error => errors.push(error.message));
        await page.route('http://oms-map.test/**', route => route.fulfill(route.request().url().endsWith('.geojson')
            ? { contentType: 'application/geo+json', body: fs.readFileSync(path.join(resources, 'ukraine-oblasts.geojson')) }
            : { contentType: 'text/html', body: '<div id="map-host" style="position:relative;width:100%;height:600px"></div>' }));
        await page.goto('http://oms-map.test/');
        const leaflet = fs.existsSync('build/date-picker-test/node_modules/leaflet/dist/leaflet.js')
            ? 'build/date-picker-test/node_modules/leaflet/dist' : 'build/date-picker-test';
        await page.addStyleTag({ path: path.join(leaflet, 'leaflet.css') });
        await page.addStyleTag({ path: path.join(resources, 'styles.css') });
        await page.addScriptTag({ path: path.join(leaflet, 'leaflet.js') });
        await page.addScriptTag({ path: path.join(resources, 'map-regions.js') });
        await page.evaluate(() => {
            window.mapTest = L.map('map-host').setView([48.7, 31], 6);
            window.mapLanguage = 'uk';
            omsRegionMap.attach(mapTest, () => mapLanguage);
            window.testProjects = L.layerGroup([L.marker([49, 31], { icon: L.divIcon({ html: 'SP' }) })]).addTo(mapTest);
            omsRegionMap.update([{ id: 'p', regionKey: 'Хмельницька область', disbursedEurCents: 300000, parentId: '' }]);
            const legend = L.control({ position: 'bottomright' });
            legend.onAdd = () => {
                const element = L.DomUtil.create('div', 'oms-status-legend');
                element.style.cssText = 'background:white;padding:12px';
                element.textContent = 'Активний · Завершено';
                return element;
            };
            legend.addTo(mapTest);
            L.control.layers({}, omsRegionMap.overlays(testProjects), { collapsed: false }).addTo(mapTest);
        });
        await page.waitForFunction(() => Object.values(omsRegionMap.overlays())[0].getLayers().length === 1);
        for (const width of [1000, 390]) {
            await page.setViewportSize({ width, height: 800 });
            await page.evaluate(() => mapTest.invalidateSize());
            const rect = await page.evaluate(() => {
                const map = document.getElementById('map-host').getBoundingClientRect();
                const legend = document.querySelector('.oms-status-legend').getBoundingClientRect();
                return { inside: legend.left >= map.left && legend.right <= map.right && legend.top >= map.top && legend.bottom <= map.bottom, height: legend.height };
            });
            assert.ok(rect.inside && rect.height > 0, `Legend inside ${width}px map`);
        }
        await page.getByText('Виплати за областями, EUR', { exact: true }).click();
        await page.getByText('Субпроєкти', { exact: true }).click();
        assert.ok(await page.evaluate(() => !mapTest.hasLayer(testProjects) && !!document.querySelector('.oms-map-spending-bar')));
        await page.getByText('Субпроєкти', { exact: true }).click();
        const result = await page.evaluate(() => {
            const before = { center: mapTest.getCenter(), zoom: mapTest.getZoom() };
            const [boundaries, spending] = Object.values(omsRegionMap.overlays());
            const count = boundaries.getLayers()[0].getLayers().length;
            for (let i = 0; i < 10; i++) { mapTest.addLayer(spending); mapTest.removeLayer(spending); }
            mapTest.addLayer(spending);
            const aboveBoundaries = Number(getComputedStyle(mapTest.getPane('oms-region-spending')).zIndex) >
                Number(getComputedStyle(mapTest.getPane('overlayPane')).zIndex);
            const amount = document.querySelector('.oms-map-spending-value').textContent;
            const bar = document.querySelector('.oms-map-spending-bar').getBoundingClientRect();
            const caption = document.querySelector('.oms-map-spending-value').getBoundingClientRect();
            const captionAboveBar = caption.bottom < bar.top;
            const foreground = Number(getComputedStyle(mapTest.getPane('oms-region-spending-labels')).zIndex) >
                Number(getComputedStyle(mapTest.getPane('markerPane')).zIndex);
            const hasProjectToggle = omsRegionMap.overlays(testProjects)['Субпроєкти'] === testProjects;
            mapTest.removeLayer(testProjects);
            const hiddenProjectsRetainAmounts = spending.getLayers().length === 1 && testProjects.getLayers().length === 1;
            mapTest.addLayer(testProjects);
            omsRegionMap.update([]);
            const empty = spending.getLayers().length;
            mapLanguage = 'en';
            omsRegionMap.update([{ id: 'p', regionKey: 'Хмельницька область', disbursedEurCents: null }]);
            return { count, amount, empty, aboveBoundaries, captionAboveBar, foreground, hasProjectToggle, hiddenProjectsRetainAmounts, missing: spending.getLayers().length,
                english: Object.keys(omsRegionMap.overlays()), unchanged: before.zoom === mapTest.getZoom() && before.center.equals(mapTest.getCenter()) };
        });
        assert.equal(result.count, 27);
        assert.match(result.amount, /3.?000/);
        assert.equal(result.empty, 0);
        assert.equal(result.missing, 0);
        assert.equal(result.unchanged, true);
        assert.equal(result.aboveBoundaries, true);
        assert.equal(result.captionAboveBar, true);
        assert.equal(result.foreground, true);
        assert.equal(result.hasProjectToggle, true);
        assert.equal(result.hiddenProjectsRetainAmounts, true);
        assert.ok(result.english.includes('Oblast boundaries'));
        await page.evaluate(() => {
            mapLanguage = 'uk';
            omsRegionMap.update([
                { id: 'zk', regionKey: 'Закарпатська область', disbursedEurCents: 98765432100 },
                { id: 'if', regionKey: 'Івано-Франківська область', disbursedEurCents: 98765432100 }
            ]);
        });
        for (const width of [1000, 390]) for (const zoom of [5, 6, 8]) {
            await page.setViewportSize({ width, height: 800 });
            await page.evaluate(zoom => { mapTest.invalidateSize({ pan: false }); mapTest.setView([48.5, 24], zoom, { animate: false }); }, zoom);
            await page.waitForFunction(() => {
                const labels = [...document.querySelectorAll('.oms-map-spending-value')].filter(el => getComputedStyle(el.parentElement).visibility !== 'hidden');
                if (labels.length !== 2) return false;
                const [a, b] = labels.map(el => el.getBoundingClientRect());
                return a.right <= b.left || b.right <= a.left || a.bottom <= b.top || b.bottom <= a.top;
            });
        }
        const stacking = await page.evaluate(() => {
            L.tooltip({ permanent: true, direction: 'center' }).setLatLng(mapTest.getCenter()).setContent('Tooltip above clusters').addTo(mapTest);
            const z = name => Number(getComputedStyle(mapTest.getPane(name)).zIndex);
            return z('tooltipPane') > z('markerPane') && z('tooltipPane') > z('oms-region-spending-labels') && z('popupPane') > z('markerPane');
        });
        assert.equal(stacking, true, 'Tooltips/popups must be above project clusters and financial captions');
        assert.deepEqual(errors, []);
        console.log('PASS: real Leaflet, 27 boundaries, visible legend at desktop/mobile widths, financial layer, filter refresh, UA/EN, repeated toggles, no browser errors');
    } finally { await browser.close(); }
})().catch(error => { console.error(error); process.exitCode = 1; });
