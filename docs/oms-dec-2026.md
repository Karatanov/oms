# OMS requests, 7–8 December 2026

## Customer follow-up, 23 December

- Procurement reset is now in the top page heading as well as the table
  toolbar. It clears search, tranche, oblast, SP, type, method, status and chart
  month, resets pagination, and cancels a pending chart-scroll request.
- Dashboard latest inspections now show localized object/project names below
  code/date, with two-line wrapping. The oblast selector is a separate outlined
  panel. Names reuse the authorized project context; guests do not request or
  receive additional project details. Five-report paging and region counts stay.
- Both inspection-month charts now drill down to reports by full YYYY-MM
  inspection date. A removable month chip and reset clear the period; choosing
  a year clears an older month. A chart click clears conflicting table-only
  filters (charts describe the whole registry) and scrolls to report results.
- Renamed the registry action and creation-page heading to “Завантажити
  інспекцію” / “Upload inspection”, using the upload icon. Existing form/import
  behavior and permissions are unchanged.
- Two actual Kotlin/JUnit period-predicate tests passed locally, including
  cross-year separation and clearing the month/year. UI wiring/localization
  regression checks added to CI. Full Compose build/browser verification and
  production rollout are tracked separately, not implied by these local tests.

## Dashboard and map corrections, 22 December

- Regional payment label overlap: measured screen-space placement separates
  Zakarpattia/Ivano-Frankivsk labels and other nearby amounts across zoom and
  viewport changes, with leader lines to the original bars. Map financial
  data and bar positions are unchanged. Explicit tooltip pane z-index fixes
  project clusters covering oblast/hromada/tooltips. Real Chromium regression
  covers the two western oblasts at 1000/390px and zooms 5/6/8, plus stacking;
  MapLibre and hromada browser tests also passed locally.

- Added an optional Hromada boundaries layer, sourced from the pinned OCHA/HDX
  ADM3 snapshot (valid 11 November 2026, updated 18 December). Names are localized
  UA/EN on hover/tap. The original 48 MB member is simplified/topology-preserved
  and locally packaged (~1.38 MB gzip), loaded only on selection; only the
  viewport's contours are drawn with Canvas. Repeat selection uses memory cache,
  failures have retry, cancellation prevents stale reappearance. It does not
  alter projects, filters or financial totals. Source coverage/Sevastopol's
  documented split and schematic/non-cadastral limitations are recorded in
  `documentation/MAP_HROMADAS.md`. Browser and data-integrity regressions passed
  locally; production status remains separate from these checks.

- Signed-contract count and amount charts now recognize the actual API keys
  `dashboard_contract_works/technical_supervision/engineer_consultant` in the
  shared palette. Colors match Procurement Type chips: W blue, TS purple,
  CSC green. Previously unmatched API keys fell through to neutral gray.
  Values, sorting and aggregation are unchanged; palette regressions added.

- Dashboard approved-financing map: removed the fixed 480dp maximum width.
  The map fills the chart card's available width while retaining its geographic
  aspect ratio and existing hover/click coordinate mapping.

- Regional disbursements on the map now use purple columns instead of teal
  circles. Numeric captions are placed above each bar in a separate foreground
  pane, so bars/project markers cannot cover them. Added an independent
  Subprojects overlay checkbox; hiding markers does not filter financial data
  or clear the project list. The project-status legend hides with its layer.

- PDF inspection preview: the eye action now opens the original authenticated
  PDF directly in a browser tab, without the read-only SIR information screen.
  XLS/XLSX retain the existing SIR preview. Shared navigation covers the
  Dashboard and inspection registry. No bearer token in a URL; native PDF Blob
  is revoked when its viewer closes; blocked popups use the current tab.
  Chromium preview, XLS fallback, 401 handling and localized/offline timeout
  checks passed locally. PDF editing is still unsupported, as before.
- Payment Monitoring: PDF export moved to the header row, right of the title,
  before collapse/expand. Mobile uses a compact PDF icon with accessible name;
  desktop keeps the label. Export scope, filters and sorting are unchanged.

- Follow-up: five selectable backgrounds in the existing top-right layer
  control: OSM, satellite, MapLibre Standard/Light/Dark. MapLibre GL JS is
  lazy-loaded through the Leaflet bridge; no Compose dependency or duplicate
  project/filter implementation. Actual Chromium rendering, a real public
  OpenFreeMap style/tiles check, provider failure/retry and disabled-WebGL
  fallback passed locally. CI and production rollout are separate; details in
  `documentation/MAP_VARIANTS.md`.

- Implemented in `84c78ae4`: approved-financing Ukraine map restored to the
  left of the regional financing-structure chart; responsive stacking retained.
- Latest inspection reports now use compact code/date links, five per page,
  simple previous/next controls (hidden for a single page), no descriptions or
  carousel arrows. Region filtering and counts remain available.
- Confirmed the production legend bug with browser DOM measurements: the
  legend was absolutely positioned outside the map rectangle. Restored
  Leaflet's relative/floated control layout and verified it in Chromium at
  desktop and mobile widths.
- Payment transaction title/table/pagination now use a vertical Column rather
  than an overlapping Box. Procurement reset moved from the wide table header
  to the top toolbar in both responsive layouts.
- Added locally packaged, attributed geoBoundaries/OSM oblast boundaries and
  an optional EUR disbursement bubble layer in the existing layer selector.
  Filtered source amounts are reused without conversion or parent/lot double
  counting. Missing currency data remain unknown. MapLibre Compose was
  evaluated, not introduced: its web target is currently Alpha.
- Removed artificial marker-coordinate offsets; clustering/spiderfy still
  handles overlapping points. KM08_05 is **not** claimed precisely located:
  source match is only Krasyliv settlement centre. The card now warns while
  those source coordinates remain in use. Approved facility GPS is required
  before changing the stored location. Hromada boundaries are not included.
- Local verification: 188 pure-source Kotlin/JUnit financial/PDF tests, 5 map
  data/layout tests, real Leaflet Chromium desktop/mobile checks, 14 packaging
  and release tests, 44 Kotlin/JS regex checks and button-cursor policy passed.
  Full local Gradle remains blocked before compilation by the loopback error;
  complete builds and automatic VPS deployment are tracked separately in CI.

- [x] Login in both languages, including startup HTML — UR III / TA and OMS only.
- [x] Sidebar brand opens Dashboard without icon. Renew route even on repeat selection.
- [x] Procurement reset already clears search, tranche, oblast, subproject, type, method, status and chart month. Check visibility.
- [x] Finance chart selection should scroll to payment register.
- [x] Map legend bottom right. Other map changes await discussion.
- [x] Dashboard financing by oblast (UAH) from Finance, paid EIB next to completion. Implemented 21 December: the same three investment columns, per-column parent/lot exclusion and the same reusable regional chart. Completion and EIB-payment charts are adjacent. No additional payment-source download.
- [x] Dashboard PDF download. Implemented 21 December: printable tables for the selected tranche's KPIs and all chart datasets, UA/EN, shared PDF renderer and pagination; this is a data snapshot, not a screenshot of the charts. Font/layout examples rendered and inspected; production verification pending CI/deployment.
- [x] Latest inspection reports instead of photos, five per view, left oblast counts and filter. Implemented 21 December for authorized report readers using the existing reports/project endpoints; newest-first, five per page, region counts over the entire selected tranche. Dashboard no longer requests report photos. Guests retain only the overview's existing recent-report metadata and cannot open reports or request the full registry.
- [ ] 22 December supersedes the 16 December clarification: the customer wants the supplied PDFs in Inspection Reports, not ordinary Documents. Native PDF inspection import, read-only source viewing/download and byte-identical PDF export are implemented; pending complete CI/deployment and production upload. No fake SIR form fields or automatically inferred HSE findings are generated.
- [ ] Upload the six supplied PDFs to their exact subprojects: KM08_01, KM08_03, KS08_03, PL05A_03, ZP08_05 and CK08_05. The files are now available; all six source codes/dates passed local PDFBox parsing. Check register matches and existing source bytes before upload; preserve originals. Existing reports identified in the UI: VO09_01 (28 October 2026) and VO09_03 (22 September 2026). The customer requests replacing old reports; no deletion has been executed. Verify all new reports first and obtain action-time confirmation of exact old targets before permanent deletion.
- [ ] Admin-only recent logons and website visit statistics with IP, country and optional VPN indication. PARTIAL, 21 December: successful-login and authenticated/guest workspace-open events are persisted in the existing local audit database; admin-only 30-day totals and latest 100 events, with IP and no-store responses. Local DB-IP Country Lite (pinned December 2026 snapshot) is packaged in the Docker image, with checksum verification and linked attribution. Countries are localized UA/EN; status/build date are displayed. New client addresses are resolved from the right of the XFF chain only for configured trusted proxy peers. Old private proxy IPs cannot be reconstructed. No external analytics scripts, cookies or visitor-IP uploads. Counts begin after deployment; anonymous login-page visits are not counted. Separate local known-VPN IPv4/IPv6 data now provide qualified indications with snapshot date, not definitive VPN verdicts. Retention configuration and broader anonymous-visit counting remain open; no historical counts are invented.
- [x] OMS feedback form shows omsadmin@umitaf.eu and a placeholder phone marked as an example in Ukrainian and English. Replace the placeholder when a real number is supplied.

## Verification and remaining configuration, 21 December
- Local pure-source financial/PDF tests: 188 passed; source grouping/parent-lot exclusion and bilingual PDF sections covered. Full Gradle builds are blocked locally before compilation by `Unable to establish loopback connection`; CI must compile the complete server and Compose app and run browser regressions before release is considered verified.
- Added a server authorization regression for anonymous/guest access to the IP-statistics endpoint; execution is part of CI, not claimed as locally passed.
- Country integration uses [DB-IP Country Lite](https://db-ip.com/db/download/ip-to-country-lite), CC BY 4.0. Source/release/checksum/license are recorded in `deploy/geoip/source.json` and `NOTICE.txt`; updates require replacing that pinned release and rebuilding. The MMDB is not committed into Git. The official uncompressed SHA1 was cross-checked and matches the downloaded December dataset; image builds verify its gzip SHA256. No third-party lookup receives visitors' IP addresses.
- Basic GeoIP country data is not a VPN-detection service. A separate local X4BNet known-VPN IPv4/IPv6 snapshot now supplies indications, not a verified VPN verdict. Admin UI distinguishes list match, no match and unknown; current snapshot date/status is shown in UA/EN. Invalid/private IPs or missing/corrupt/over-90-day-old data remain unknown. No external visitor-IP uploads, access restrictions or auth changes. Datacenter-only networks are not treated as VPN evidence. Pinned revision/checksums/licensing and update instructions are in `deploy/vpn/`. Existing logs use the current snapshot, not historical VPN attribution. Docker's default trusted ranges cover the unexposed private Traefik bridge; deployments exposing the application directly must override `OMS_TRUSTED_PROXY_CIDRS` appropriately (empty means no proxy trust).
- GeoIP checks: 6 Kotlin/JUnit tests passed against the real pinned database; 3 archive-validation tests passed. The frontend's JVM-only `toSortedMap` regression was corrected in `bce6b345`; full browser/rollout verification remains separate from these local checks.
- VPN checks: 5 Kotlin/JUnit tests passed, including the real pinned IPv4/IPv6 snapshot, range boundaries/overlaps, unknown/private addresses, missing/corrupt/stale/future data. Four offline packaging tests passed. Full Gradle compilation remains blocked locally by the loopback environment error; complete backend/frontend builds run in CI. Deployment and live UI verification are separate from these local checks.
