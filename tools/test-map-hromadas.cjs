const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const zlib = require('node:zlib');
const source = fs.readFileSync('composeApp/src/webMain/resources/ukraine-hromadas.geojson');
const data = JSON.parse(source);
test('pinned OCHA community snapshot retains all distinct government source identities', () => {
    assert.equal(data.omsSource.validFrom, '2026-11-11');
    assert.equal(data.omsSource.updated, '2026-12-18');
    assert.equal(data.omsSource.sourceFeatureCount, 1776);
    assert.equal(data.omsSource.mergedSourcePieces, 1);
    assert.equal(data.features.length, 1775);
    assert.equal(new Set(data.features.map(feature => feature.properties.code)).size, data.features.length);
    assert.equal(data.features.filter(feature => feature.properties.code === 'UA8500000').length, 1);
    assert.ok(data.features.some(feature => feature.properties.nameUk === 'Красилівська'));
    assert.ok(data.features.some(feature => feature.properties.regionEn.includes('Crimea')));
    assert.ok(zlib.gzipSync(source).length < 1500000, 'Lazy geometry must stay compact in transit');
});
test('every feature has bilingual names, a geographic bounding box and closed polygon rings', () => {
    for (const feature of data.features) {
        const p = feature.properties;
        for (const key of ['nameUk', 'nameEn', 'regionUk', 'regionEn']) assert.ok(p[key]?.trim());
        assert.equal(feature.bbox.length, 4); assert.ok(feature.bbox.every(Number.isFinite));
        assert.ok(['Polygon', 'MultiPolygon'].includes(feature.geometry.type));
        const polygons = feature.geometry.type === 'Polygon' ? [feature.geometry.coordinates] : feature.geometry.coordinates;
        for (const polygon of polygons) for (const ring of polygon) {
            assert.ok(ring.length >= 4); assert.deepEqual(ring[0], ring.at(-1));
            for (const [x, y] of ring) assert.ok(x >= feature.bbox[0] && y >= feature.bbox[1] && x <= feature.bbox[2] && y <= feature.bbox[3]);
        }
    }
});
test('production precompresses optional GeoJSON for the existing static file handler', () => {
    const docker = fs.readFileSync('Dockerfile', 'utf8');
    assert.equal((docker.match(/-name '\*\.geojson'/g) || []).length, 2);
});
