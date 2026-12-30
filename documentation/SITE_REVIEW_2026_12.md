# OMS site and documentation review — December 2026

## Scope and evidence

This is a bounded engineering review, not a claim that every business case or
production database record has been audited. The baseline release is
`fa3a25da8f73ec0a791295bfac60114870986129`: its backend, browser and container
workflows completed successfully. Changes below have their own subsequent
commit/release status; a baseline success does not verify a later release.

No production imports, record edits, deletes, role changes, credentials or
Google consent settings are performed by this review. Browser tests use the
actual compiled frontend with disposable local API fixtures. Source checks
are explicitly not equivalent to browser or server integration tests.

## Confirmed corrections

| Area | Finding and correction | Verification |
| --- | --- | --- |
| Expired-session startup | HTML login at `app.html?startupRetry=…` redirected onto itself because every query string was forwarded unconditionally. Forward entry links only when not already at the app path; preserve the hash. | Chromium regression for the VPS and Pages paths, failed before correction; restored login remains interactive and startup overlay is hidden. |
| Login UA/EN | Lightweight login exposed backend/network error text, with Ukrainian-only guest/reset feedback and a stale password-eye label. Use localized messages for invalid credentials, temporary locks, service/network failures, guest failure and reset guidance; update Show/Hide password labels with language/state. | Chromium fixtures for HTTP 401/423/503, network abort, guest failure, language switching and successful retry. No authentication/authorization semantics changed. |
| Runtime/deployment docs | README and architecture incorrectly called WasmGC the production target and treated the retired Render API as current production. | Matched Dockerfile, workflow, build targets and deployment profile code. Production is Kotlin/JS with Skiko WASM, served from the VPS with a lightweight HTML login. |
| API reference | Error property was documented as `code` instead of `error`; browser Bearer restoration was described as absent. | Matched `ErrorResponse.kt`, `auth.js`, `AuthRoutes.kt` and `OmsApiClient.kt`. |
| Database/operations docs | Fixed migration-version limits and old seed counts were presented as current state. | Document profile/dialect histories, shared schema location, readiness checks and historical-seed limitations instead; no migration modified or run. |

## Review boundaries and follow-up

- The existing financial/browser fixture verifies real composition/navigation,
  filtering, recovery and logout/login; it does not certify live financial
  totals or source workbooks. Production imports require an explicitly scoped
  data task, validated source and backup.
- Map positions marked as approximate still need an approved facility address
  or GPS; regional/settlement centres must not be silently relabelled exact.
- Site legal pages being reachable does not establish legal compliance or
  completion of CASA. Google verification/security assessment is a separate
  process; do not alter OAuth scopes as part of UI cleanup.
- Country/VPN snapshots are pinned, approximate/local datasets. Review their
  freshness and qualified wording; do not invent historical client addresses
  or infer a definitive VPN verdict from a country.
- Generated DOCX manuals and historical dated audit reports were not regenerated
  by this pass. The current Markdown entry points and route/source definitions
  take precedence for runtime details. Historical evidence should not be
  rewritten to imply it was executed against the current release.
- Local full Gradle execution has previously failed before compilation with
  `Unable to establish loopback connection`. Report the result of the current
  attempt and rely on exact-commit CI for complete builds, not on source guards.

## Executed in this pass

- 32 offline Node tests passed: documentation contracts/links, funding-map
  tooltip wiring, shared chart colours, regional/community geometry, download
  timeouts and authenticated inspection-preview routing. These include source
  guards and isolated transport fixtures, not a full server test suite.
- Existing web-regex (45 cases), button-cursor and clipboard guards passed.
- Real Chromium: lightweight login/recovery on VPS and Pages paths, UA/EN error
  scenarios, keyboard password labels, visible legal links and successful login.
  The expired-session query test failed against the original HTML and passed
  after the forwarding correction.
- Real compiled Compose: route transitions across Projects, Procurement,
  Documents, Financial Monitoring, project creation, Inspections, Dashboard
  and Administration; delayed/failed responses, retries/history and independent
  admin traffic failure. Financial workspace import UI uses intercepted local
  fixture uploads only, plus filter/reset/logout/login checks. The artifact
  is from `49341a70` (the same application source as baseline `fa3a25da`, whose
  follow-up changed only the browser test).
- Real Leaflet/Chromium: oblast map/legend desktop/mobile, hromada lazy loading,
  UA/EN names, failed-source retry/cancellation, retained map state and MapLibre
  backgrounds/provider recovery passed.
- Public production GET checks: login/app HTML, privacy, terms, robots, sitemap,
  version, health and readiness returned 200. Anonymous session and admin-traffic
  requests returned 401 as expected. The exact baseline revision matched the
  live `/version`, and all required baseline workflows were successful.

These checks do not claim that this pass's new commit is deployed. Use its own
exact-SHA CI/deployment and production revision to establish that separately.

## Re-run checks

```sh
node --test tools/test-documentation-contracts.cjs
node tools/test-login-entrypoint.cjs
node tools/test-startup-retry.cjs
node tools/check-release-status.mjs
```

The browser tests require Playwright/Chromium (installed by the existing CI).
For the existing compiled-app checks, package a matching frontend artifact using
`tools/assemble-pages.cjs`, set `OMS_SMOKE_ASSETS` to that directory, then run
`tools/test-route-transitions.cjs` and `tools/test-financial-workspace.cjs`.
Only the release-status command contacts production, read-only. A completed CI
run, deployed revision and live browser acceptance remain distinct states;
see [release verification](RELEASE_STATUS.md).
