const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const test = require('node:test');
const path = require('node:path');
const resources = path.resolve(__dirname, '../composeApp/src/webMain/resources');
const context = vm.createContext({});
vm.runInContext(fs.readFileSync(path.join(resources, 'map-regions.js'), 'utf8'), context);
const summarize = context.omsRegionMap.summarize;
const row = (id, cents, parentId = '', regionKey = 'Хмельницька область') => ({ id, parentId, regionKey, disbursedEurCents: cents });

test('regional cash uses filtered records and counts parent rollups only once', () => {
    const result = summarize([row('parent', 300), row('lot1', 100, 'parent'), row('lot2', 200, 'parent')]);
    assert.equal(result.get('Хмельницька область').cents, 300);
    assert.equal(result.get('Хмельницька область').count, 1);
    assert.equal(summarize([row('lot1', 100, 'parent'), row('lot2', 200, 'parent')]).get('Хмельницька область').cents, 300);
    assert.equal(summarize([row('lot1', 100, 'parent')]).get('Хмельницька область').cents, 100);
});
test('duplicates do not increase cash and currencies are never guessed', () => {
    assert.equal(summarize([row('a', 50), row('a', 50)]).get('Хмельницька область').cents, 50);
    assert.equal(summarize([row('a', null), row('b', 50)]).get('Хмельницька область').cents, null);
    assert.equal(summarize([row('a', Number.MAX_SAFE_INTEGER), row('b', 50)]).get('Хмельницька область').cents, null);
    assert.equal(summarize([row('a', 0)]).get('Хмельницька область').cents, 0);
});
test('pinned geometry includes all 27 administrative units with geographic coordinates', () => {
    const geo = JSON.parse(fs.readFileSync(path.join(resources, 'ukraine-oblasts.geojson')));
    assert.equal(geo.type, 'FeatureCollection');
    assert.equal(geo.features.length, 27);
    assert.equal(new Set(geo.features.map(feature => feature.properties.shapeISO)).size, 27);
    assert.ok(geo.features.some(feature => feature.properties.shapeISO === 'UA-43'));
    for (const feature of geo.features) {
        assert.ok(['Polygon', 'MultiPolygon'].includes(feature.geometry.type));
        const check = value => {
            if (typeof value[0] === 'number') {
                assert.ok(value[0] >= 21 && value[0] <= 41);
                assert.ok(value[1] >= 44 && value[1] <= 53);
            } else value.forEach(check);
        };
        check(feature.geometry.coordinates);
    }
});
test('Leaflet controls participate in corner layout instead of overflowing the map', () => {
    const css = fs.readFileSync(path.join(resources, 'styles.css'), 'utf8');
    assert.match(css, /#map-host \.leaflet-control \{ position: relative; float: left; clear: both;/);
    const html = fs.readFileSync(path.join(resources, 'index.html'), 'utf8');
    assert.match(html, /const coordinates = \[lat, lng\]/);
    assert.doesNotMatch(html, /duplicateIndex|coordinateUsage/);
});
test('Finance transaction siblings use vertical layout and Procurement reset stays above the table', () => {
    const screens = path.resolve(__dirname, '../composeApp/src/webMain/kotlin/oms/screens');
    const finance = fs.readFileSync(path.join(screens, 'FinancialScreen.kt'), 'utf8');
    const register = finance.slice(finance.indexOf('var registerTop by remember'));
    assert.match(register, /Column\(Modifier\.fillMaxWidth\(\)\.onGloballyPositioned\s*\{\s*registerTop = it\.positionInRoot\(\)\.y\s*onRegisterPosition\(registerTop\)\s*\},\s*verticalArrangement = Arrangement\.spacedBy\([^)]+\)\)\s*\{\s*PaymentMonitoringTransactionTable\(/);
    assert.match(register, /onReturnToRegister = \{ onScrollToSection\(registerTop\) \}/);
    const procurement = fs.readFileSync(path.join(screens, 'ProcurementScreen.kt'), 'utf8');
    assert.equal((procurement.match(/ProcurementResetFiltersButton\(hasActiveFilters, ::resetFilters\)/g) || []).length, 2);
    assert.doesNotMatch(procurement, /3 -> ProcurementResetFiltersButton/);
    const dashboard = fs.readFileSync(path.join(screens, 'dashboard/DashboardInspectionList.kt'), 'utf8');
    assert.doesNotMatch(dashboard, /PageArrow|report.summary/);
    assert.match(dashboard, /row\.code\.ifBlank.*row\.report\.inspectionDate\.toOmsDate/);
});
test('Dashboard funding map fills its chart card without the old 480dp width cap', () => {
    const source = fs.readFileSync(path.resolve(__dirname, '../composeApp/src/webMain/kotlin/oms/screens/AnalyticsCharts.kt'), 'utf8');
    const map = source.slice(source.indexOf('private fun UkraineFundingMap('), source.indexOf('private fun formatFundingMapAmount'));
    assert.doesNotMatch(map, /widthIn\(/);
    assert.match(map, /\.fillMaxWidth\(\)\s*\.aspectRatio\(ukraineMapWidth \/ ukraineMapHeight\)/);
});
test('nearby western oblast labels separate without changing source anchors', () => {
    const input = [{ id: 'Zakarpattia', x: 100, y: 110, width: 110, height: 22 },
        { id: 'IvanoFrankivsk', x: 130, y: 115, width: 115, height: 22 }];
    const copy = JSON.stringify(input);
    for (const width of [300, 1000]) {
        const labels = context.omsRegionMap.packLabels(input, width, 350);
        assert.equal(labels.filter(label => label.visible).length, 2);
        const [a, b] = labels;
        assert.ok(a.left + a.width <= b.left || b.left + b.width <= a.left || a.top + a.height <= b.top || b.top + b.height <= a.top);
        for (const label of labels) assert.ok(label.left >= 0 && label.top >= 0 && label.left + label.width <= width && label.top + label.height <= 350);
    }
    assert.equal(JSON.stringify(input), copy);
});
