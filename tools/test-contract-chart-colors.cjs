const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const root = 'composeApp/src/webMain/kotlin/oms/';
const palette = fs.readFileSync(root + 'theme/FinancialColors.kt', 'utf8').split('object InvestmentColors')[0];
const colors = new Map();
for (const entry of palette.matchAll(/((?:"[^"]+"[\s,]*)+)->\s*OmsColors\.(\w+)/g)) {
    for (const alias of entry[1].matchAll(/"([^"]+)"/g)) colors.set(alias[1], entry[2]);
}
test('actual Dashboard contract keys have exactly the Procurement type-chip colors', () => {
    const server = fs.readFileSync('server/src/main/kotlin/oms/urp3/service/DashboardService.kt', 'utf8');
    const expected = { works: ['W', 'Information'], technical_supervision: ['TS', 'Purple'], engineer_consultant: ['CSC', 'Success'] };
    for (const [type, [code, color]] of Object.entries(expected)) {
        assert.ok(server.includes(`"dashboard_contract_${type}"`));
        assert.equal(colors.get(`dashboard_contract_${type}`), colors.get(code));
        assert.equal(colors.get(type), color);
        assert.equal(colors.get(code), color);
    }
    assert.equal(new Set(Object.keys(expected).map(type => colors.get(`dashboard_contract_${type}`))).size, 3);
});
test('USIF contract categories use four distinct matching badge and chart colors', () => {
    const types = fs.readFileSync('shared/src/commonMain/kotlin/oms/urp3/StandaloneContractType.kt', 'utf8');
    for (const [code, key, color] of [['C', 'design', 'Purple'], ['W', 'works', 'Information'], ['G', 'equipment', 'Warning'], ['IC', 'implementation_consultant', 'Success']]) {
        assert.ok(types.includes(`"${code}", "dashboard_contract_${key}"`));
        assert.equal(colors.get(`dashboard_contract_${key}`), color);
        assert.equal(colors.get(code), color);
    }
});
test('count and amount charts both use the shared semantic palette, not translated labels or ordering', () => {
    const chart = fs.readFileSync(root + 'screens/AnalyticsCharts.kt', 'utf8');
    assert.match(chart, /titleKey\.contains\("signed_contract"\) -> oms\.theme\.paymentPurposeColor\(metric\.label\)/);
    const dashboard = fs.readFileSync(root + 'screens/dashboard/DashboardScreen.kt', 'utf8');
    assert.match(dashboard, /MetricsChart\(\s*"signed_contracts_by_type"/);
    assert.match(dashboard, /MetricsChart\(\s*"signed_contract_value_by_type"/);
    const procurement = fs.readFileSync(root + 'screens/ProcurementScreen.kt', 'utf8');
    assert.match(procurement, /type in setOf\("W", "TS", "CSC", "C", "G", "IC"\) -> oms\.theme\.paymentPurposeColor\(type\)/);
});
