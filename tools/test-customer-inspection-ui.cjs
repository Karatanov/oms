const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const root = 'composeApp/src/webMain/kotlin/oms/';
test('Procurement reset is available in the page heading before charts and clears every table cut', () => {
    const source = fs.readFileSync(root + 'screens/ProcurementScreen.kt', 'utf8');
    const heading = source.slice(source.indexOf('PageHeading('), source.indexOf('oms.components.AdaptiveChartRow('));
    assert.match(heading, /onClick = ::resetFilters/);
    const reset = source.slice(source.indexOf('fun resetFilters()'), source.indexOf('fun scrollBy('));
    for (const field of ['trancheFilter', 'oblastFilter', 'subprojectFilter', 'contractTypeFilter', 'procurementMethodFilter', 'statusFilter', 'signedContractMonthFilter']) assert.ok(reset.includes(field + ' = null'));
    assert.match(reset, /search = ""/); assert.match(reset, /currentPage = 0/);
});
test('Dashboard report names use localized project context and oblast controls have a border', () => {
    const source = fs.readFileSync(root + 'screens/dashboard/DashboardInspectionList.kt', 'utf8');
    assert.match(source, /row\.project\?\.localizedName\(\)/);
    assert.match(source, /border = BorderStroke\(1\.dp, MaterialTheme\.colorScheme\.outlineVariant\)/);
    assert.match(source, /if \(canOpen\) Regions/);
    assert.doesNotMatch(source, /\.height\(32\.dp\)/);
});
test('both monthly charts select a visible removable period and the result predicate observes it', () => {
    const source = fs.readFileSync(root + 'screens/ReportsScreen.kt', 'utf8');
    assert.equal((source.match(/onItemClick = ::selectInspectionMonth/g) || []).length, 2);
    assert.match(source, /inspectionMatchesPeriod\(it\.report\.inspectionDate, inspectionYear, inspectionMonth\)/);
    assert.match(source, /inspectionYear = null; inspectionMonth = null/);
    assert.match(source, /ActiveFilterChip\(LocalizationManager\.t\("inspection_month_filter"\).*inspectionMonth = null/);
    assert.match(source, /contentScrollState\.animateScrollTo\(\(contentScrollState\.value \+ reportListTopInRoot/);
});
test('inspection upload labels are consistent in UA and EN without changing the form workflow', () => {
    const strings = fs.readFileSync(root + 'localization/Strings.kt', 'utf8');
    for (const key of ['new_inspection', 'create_inspection']) {
        assert.ok(strings.includes(`"${key}" to "Завантажити інспекцію"`));
        assert.ok(strings.includes(`"${key}" to "Upload inspection"`));
    }
});
