# API Handover Reference

## Financial workspace presentation update November 2026

No API schema or authorization change is needed for the regional investment chart. Existing `/financials/payment-monitoring` investment fields `totalInvestmentUah`, `eibInvestmentUah`, and `localCoFinancingUah` supply its three UAH series. Existing `/financials/progress?subprojectUuid=...` supplies scoped construction/sector execution. Page and table filter state is session-local; reload/new login reset it without changing authentication storage. See [financial workspace behavior](FINANCIAL_WORKSPACE_2026_11_25.md) for source-grain and reset rules.

`GET /financials/payment-monitoring/export-pdf` now includes both the cumulative monitoring table and a dated payment register, with source UAH/EUR amounts and payment totals. Existing `lang`, `code`, `codes`, `sort` and `ascending` parameters remain supported. Optional `month=YYYY-MM`, `year=YYYY`, and canonical `purpose` scope the dated payments; investment snapshots are not allocated to a transaction month. Invalid cash filters return 400. Explicit empty `codes` never exports the full register. Export uses the existing authorized snapshot, does not import or mutate records, and is not limited to the visible table page.

The API base is `/api/v1`; JSON is the default representation. `server/requests.http` contains development examples. There is no generated OpenAPI endpoint in Phase 1, so routes and DTOs in `server/src/main/kotlin/oms/urp3` are the code-level source of truth.

## Native PDF inspection reports

`POST /projects/{uuid}/inspection-reports/import` accepts existing XLS/XLSX SIRs
and readable UNDP Spot Check / Regular Site Monitoring PDFs (20 MB maximum).
PDFs must identify one subproject code matching the selected project and one
visit date (`DD-MMM-YYYY`) on page one; filenames do not override source dates.
Original bytes are retained in inspection-report file storage, not Documents.
An identical PDF on the same project/date returns the existing inspection.
PDF export returns original bytes, without Office conversion. Read-only viewing
from the registry, Dashboard and subproject routes offers the original PDF;
SIR form editing is blocked. HSE findings/structured SIR fields are not inferred.
`GET /inspection-reports/{uuid}/source-info` returns protected lightweight source
filename metadata without parsing the workbook; normal report access checks apply.
New imports do not delete or replace historical inspections automatically.

## Local traffic country lookup

`GET /admin/traffic?lang=uk|en` remains Administrator-only and `no-store`.
`events[].country` is a localized country estimate obtained from the locally
packaged DB-IP Country Lite database, not a remote lookup; private or unknown
addresses remain null. `geoipAvailable` and `geoipBuildDate` describe the loaded
database. Country data do not detect VPN usage.
`events[].vpn` is evaluated separately against the current locally packaged
known-VPN IPv4/IPv6 network snapshot: true means a list match (an indication,
not proof), false means no match (not proof of absence), null means uncheckable.
Missing/corrupt VPN data, snapshots older than 90 days or future-dated snapshots,
and private/invalid addresses yield null. `vpnAvailable` and `vpnBuildDate`
describe this dataset. This is a current-list assessment of logged IPs, not a
claim about VPN use at the historical event time. It is Administrator-only,
uses no remote lookup, and never gates authentication or authorization.
`POST /visits` stores authenticated workspace opens, resolving forwarded client
addresses only from configured trusted proxy peers. Historical proxy IPs are
not reconstructed. See `deploy/vps/README.md` for trust and database updates.

## Procurement chart drill-down

Dashboard overview procurement-status metrics include additive `subprojectCodes` metadata for the supporting unique subproject list. Codes are drawn from the same tranche-scoped procurement rows as the existing metric; no additional registry request is needed. Older responses without this field remain readable by the client. Procurement chart selection clears conflicting local table filters before showing the matching rows.

## Authentication and errors

- **POST** `/auth/login`, **POST** `/auth/logout`, **POST** `/auth/activate`.
- Browser calls support the HTTP-only session cookie and `Authorization: Bearer <token>`. `auth.js` attaches the tab-scoped token only to the configured API, never to third-party URLs. This is also used by authenticated downloads and previews; a bearer token must not be placed in a URL.
- Errors use an HTTP status plus `{ "error": "...", "message": "..." }` (`ErrorResponse.kt`). `400` is validation/parsing, `401` is unauthenticated or inactive, `403` is RBAC/project-scope denial, `404` is missing resource, `409` is a state/conflict condition, and login `423` denotes a temporary account lock. User-facing copy should be localized, not a raw proxy/backend exception.

## Endpoint groups

Inspection report responses include optional `authorUsername`, resolved from the report creator. Clients may display an em dash if it is absent. This is an additive field; UUIDs and existing workflow/authorization contracts are unchanged.

- Health: **GET** `/health`, **GET** `/api/v1/health`.
- Dashboard/map: **GET** `/dashboard`, **GET** `/projects/map`.
- Projects: list/detail/create/update/delete, bulk status/reassignment, XLSX export and health/safety observations under `/projects`. Detail responses additionally expose nullable `programmeDetails` for the top-level UR III programme and nullable `monitoringDetails` for imported subprojects, including stable source IDs, bilingual names, responsible organisations, DREAM/application references, source statuses and provenance. Unknown location/classification fields are returned as clean empty display values; `/projects/map` omits records without real coordinates. Create/update accept construction-contract details. The same contract fields are available for technical supervision (`technicalSupervision*`) and engineer-consultant (`engineerConsultant*`) organisations; their duration fields are calculated in the response and their planned end dates are validated. Requests also accept a keyed `amounts` map (`budget`, `engineer`, `supervision`, `construction`). Each amount snapshot contains the exact decimal source amount, EUR/UAH currency, opposite-currency equivalent, UAH-per-EUR rate, rate date and manual-edit flag. **GET** `/exchange-rates/eur` returns today's official NBU EUR rate (or the latest preceding publication date) for Admin/Project Manager forms.
- Inspections/SIR: manual create, XLS/XLSX import, report edit/delete/move/submit/review, findings, photos and original source-file download/replacement. `POST /projects/{projectUuid}/inspection-reports/manual` fills the approved SIR workbook template rather than building a generic worksheet: column widths, merged cells, fonts, borders, row heights and print layout are preserved. Its first line is the editable project name; `SITE / SITE #` is assembled from the selected subproject's number and address. The weather form uses selectable sunny/cloudy/rain/snow Material icons plus an optional numeric Celsius temperature, serialized in the workbook's `WEATHER CONDITIONS` cell (for example, `Sunny, +18 °C`). Each ongoing-work activity contains separate location, description, `Yes`/`No` per-schedule and remarks fields; the per-schedule value is written to `H13:I13` and the corresponding rows. The reference workbook's photo-attachment sheet is deliberately excluded from a manual report so it cannot carry photographs from another inspection. Uploaded photographs are then rendered on a generated `Photos` sheet in the downloadable manual XLSX, using only that report's own evidence. The full create form is also the edit form: **GET** `/inspection-reports/{reportUuid}/manual` reads the existing XLSX into that form and **PUT** `/inspection-reports/{reportUuid}/manual` writes its changes back to the same workbook, preserving its photo sheet; placement may be changed through the existing Project → Subproject → Subproject part controls. `PUT /inspection-reports/{reportUuid}/source-file` replaces a missing or incorrect XLS/XLSX source without creating a duplicate report. The system does not fabricate SIR codes from UUIDs; a source code remains optional metadata only. Administrators and Project Managers may correct a workflow status from that full edit form; Inspectors retain the normal submit-only workflow. Photos may be added to a completed report because they are inspection evidence received after the report workflow.
- Session restoration: `GET /auth/session` resolves a validated session cookie or Bearer JWT, including guest mode. The web client calls it after painting its shell. The browser token is tab-scoped in `sessionStorage` with a memory fallback where available, not `localStorage`; a new tab or expired session can require sign-in again.
- Project dates accept either manual `DD.MM.YYYY` keyboard entry or the adjacent calendar and are submitted as ISO `YYYY-MM-DD` values.
- Document types are limited to the persisted document taxonomy: Contract, Design, Estimate, Invoice, Act, Photo and Other. Project hierarchy placement is selected separately and is never written into `documents.doc_type`.
- Financials: CRUD, import and export under `/projects/{projectUuid}/financials`.
- Documents: list/upload/download/delete under `/projects/{projectUuid}/documents`.
- Procurement: list and protected approved-source refresh routes under `/procurements`. Manual `POST`, `PATCH` and `DELETE` procurement routes are intentionally unavailable: records are replaced only by the approved DB6.3 import/synchronization workflow. The atomic replacement validates the whole source before changing the registry, so a failed refresh leaves the last approved dataset intact. `SP ID`, source `Type`, `Procurement ID` and the imported spreadsheet row number are not API or database fields. Imported records preserve source-backed procurement method, tender-document type, planned publication/submission/contract dates, comments, contract type and the canonical PROZORRO tender URL in the database.
- Administration: Admin-only users CRUD and role lookup under `/users` and `/roles`.

List routes accept the filters/pagination implemented by their route DTO parsing; response metadata is represented by `PageMetadata`. Upload routes use multipart form data, validate size/type in their services, save bytes under `OMS_UPLOAD_DIR`, and persist metadata only after storage succeeds. Download performs authorization before resolving the stored file and returns controlled `404` for absent metadata or bytes.

Backend authorization is authoritative: Admin has full access; Project Manager mutates only assigned projects; Inspector writes SIR/photo content; Viewer is the authenticated read-only role. `POST /auth/guest` creates an anonymous browser session, not a user account or role; it is limited to the public map, project registry and general project-information endpoint. Financial and document mutations are Admin/PM only, and user administration is Admin only.
