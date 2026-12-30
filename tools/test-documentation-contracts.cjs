const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const read = file => fs.readFileSync(file, 'utf8');

test('onboarding identifies the real production target and exact-release verification', () => {
  const workflow = read('.github/workflows/publish-ghcr.yml');
  const readme = read('README.md');
  assert.ok(workflow.includes(':composeApp:jsBrowserProductionWebpack'));
  assert.ok(readme.includes(':composeApp:jsBrowserProductionWebpack'));
  assert.ok(readme.includes('Skiko WASM renderer'));
  assert.ok(readme.includes('node tools/check-release-status.mjs'));
  assert.ok(!readme.includes('applies migrations through V29'));
});

test('API reference matches the serialized error envelope and supported restoration paths', () => {
  assert.match(read('server/src/main/kotlin/oms/urp3/dto/ErrorResponse.kt'), /val error: String/);
  const api = read('documentation/API.md');
  assert.ok(api.includes('{ "error": "...", "message": "..." }'));
  assert.ok(api.includes('sessionStorage'));
  assert.ok(api.includes('validated session cookie or Bearer JWT'));
  assert.ok(!api.includes('without storing a bearer token in browser storage'));
});

test('current documentation entry points resolve every relative Markdown link', () => {
  for (const file of ['README.md', 'documentation/README.md', 'documentation/ARCHITECTURE.md',
    'documentation/API.md', 'documentation/DATABASE.md', 'documentation/SITE_REVIEW_2026_12.md']) {
    for (const match of read(file).matchAll(/\[[^\]]*\]\(([^)]+)\)/g)) {
      const target = match[1].replace(/^<|>$/g, '').split('#')[0];
      if (!target || /^[a-z]+:/i.test(target) || target.startsWith('/')) continue;
      assert.ok(fs.existsSync(path.resolve(path.dirname(file), decodeURIComponent(target))), `${file}: ${target}`);
    }
  }
});
