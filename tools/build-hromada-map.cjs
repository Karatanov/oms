// Offline derivation only. mapshaper is not a production/browser dependency.
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const zlib = require('node:zlib');
const mapshaper = require(path.resolve('build/map-data-tools/node_modules/mapshaper'));
const [input, output] = process.argv.slice(2);
if (!input || !output) throw new Error('Usage: node tools/build-hromada-map.cjs SOURCE.geojson OUTPUT.geojson');
const source = fs.readFileSync(input), data = JSON.parse(source);
const sourceSha256 = crypto.createHash('sha256').update(source).digest('hex');
if (sourceSha256 !== 'a94157f9cde463dd6b7fc98b757b1fbdb776a28a3186598128333d3a1e1bd97a') throw new Error('Source checksum changed; review the replacement snapshot before rebuilding');
if (data.type !== 'FeatureCollection') throw new Error('Expected ADM3 GeoJSON');
if (data.features.some(feature => feature.properties.valid_from !== '2026-11-11' || feature.properties.updated !== '2026-12-18')) throw new Error('Unexpected source snapshot; review metadata before updating');
const unique = new Map();
const features = data.features.flatMap(feature => {
    const p = feature.properties;
    if (!/^UA\d+$/.test(p.adm3_srcid) || !p.adm3_name1 || !p.adm3_name || !p.adm1_name1 || !p.adm1_name) throw new Error('Missing source identity or label');
    const properties = { code: p.adm3_srcid, nameUk: p.adm3_name1, nameEn: p.adm3_name, regionUk: p.adm1_name1, regionEn: p.adm1_name };
    if (unique.has(properties.code) && JSON.stringify(unique.get(properties.code)) !== JSON.stringify(properties)) {
        const previous = unique.get(properties.code);
        // Explicitly documented by HDX: Sevastopol has two ADM3 pieces in
        // different ADM2/ADM1 parents, sharing one government source code.
        if (properties.code !== 'UA8500000' || previous.nameUk !== properties.nameUk || previous.nameEn !== properties.nameEn) throw new Error('Conflicting community identity');
        properties.regionUk = [...new Set([previous.regionUk, properties.regionUk])].sort().join(' · ');
        properties.regionEn = [...new Set([previous.regionEn, properties.regionEn])].sort().join(' · ');
    }
    unique.set(properties.code, properties);
    return [{ type: 'Feature', properties, geometry: feature.geometry }];
});
features.forEach(feature => { feature.properties = unique.get(feature.properties.code); });
mapshaper.applyCommands('-i source.geojson -dissolve code copy-fields=nameUk,nameEn,regionUk,regionEn -simplify interval=120 keep-shapes -o result.geojson format=geojson precision=0.00001',
    { 'source.geojson': JSON.stringify({ type: 'FeatureCollection', features }) }, (error, files) => {
        if (error) throw error;
        const result = JSON.parse(files['result.geojson']);
        if (result.features.length !== unique.size) throw new Error('Community lost during simplification');
        for (const feature of result.features) {
            const bbox = [Infinity, Infinity, -Infinity, -Infinity];
            const visit = value => {
                if (typeof value[0] === 'number') {
                    const [x, y] = value;
                    if (!(x >= 22 && x <= 41 && y >= 44 && y <= 53)) throw new Error('Unexpected geographic coordinates');
                    bbox[0] = Math.min(bbox[0], x); bbox[1] = Math.min(bbox[1], y);
                    bbox[2] = Math.max(bbox[2], x); bbox[3] = Math.max(bbox[3], y);
                } else value.forEach(visit);
            };
            visit(feature.geometry.coordinates); feature.bbox = bbox;
        }
        result.omsSource = { provider: 'OCHA/HDX COD-AB', url: 'https://data.humdata.org/dataset/cod-ab-ukr',
            validFrom: '2026-11-11', updated: '2026-12-18', license: 'CC BY-IGO 3.0',
            inputSha256: sourceSha256,
            sourceFeatureCount: data.features.length, mergedSourcePieces: data.features.length - unique.size,
            count: result.features.length, simplificationMetres: 120 };
        fs.writeFileSync(output, JSON.stringify(result) + '\n');
        const bytes = fs.readFileSync(output);
        console.log(JSON.stringify({ ...result.omsSource, bytes: bytes.length, gzipBytes: zlib.gzipSync(bytes).length }));
    });
