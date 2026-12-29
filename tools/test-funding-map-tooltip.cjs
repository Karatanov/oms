const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');

const charts = fs.readFileSync('composeApp/src/webMain/kotlin/oms/screens/AnalyticsCharts.kt', 'utf8');
const map = charts.slice(charts.indexOf('private fun UkraineFundingMap('), charts.indexOf('/** Compact locale-neutral money formatter'));

test('polygon hover explicitly opens the tooltip without waiting for another parent Enter event', () => {
  assert.match(map, /enabled\s*=\s*hoveredRegion != null/);
  assert.match(map, /forceOpen\s*=\s*hoveredRegion != null/);
  assert.match(map, /hoveredRegion = ukraineFundingMapRegions\.firstOrNull \{ it\.contains\(point\) \}/);
  assert.match(map, /PointerEventType\.Exit\) \{ hoveredRegion = null \}/);
});

test('tooltip follows the hovered oblast and selected currency, not the colour intensity amount', () => {
  const tooltip = map.slice(map.indexOf('tooltip = {'), map.indexOf('Canvas('));
  assert.match(tooltip, /localizedUkraineRegion\(region\.name\)/);
  assert.match(tooltip, /formatFundingMapAmount\(amounts\[region\.name\] \?: 0\.0\)/);
  assert.ok(tooltip.includes('$currency'));
  assert.ok(!tooltip.includes('intensityAmounts['));
});

test('hover highlighting and subproject navigation remain connected to the same polygons', () => {
  assert.match(map, /val isHovered = region == hoveredRegion/);
  assert.match(map, /onOpenProjectsByRegion\(it\.name\)/);
});
