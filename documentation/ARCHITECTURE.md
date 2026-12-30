# OMS Phase 1 Architecture

## Runtime view

```mermaid
flowchart LR
    Browser[Browser / Compose Kotlin JS and Skiko WASM] -->|same-origin HTTPS| Ktor[ua-oms.com Ktor API and static assets]
    Preview[Legacy GitHub Pages preview] -->|HTTPS and scoped Bearer JWT| Ktor
    ApiClient[API client] -->|Bearer JWT| Ktor
    Ktor --> Services[Domain services and RBAC]
    Services --> Repositories[Exposed repositories]
    Repositories --> MySQL[(MySQL 8 / TiDB-compatible endpoint)]
    Services --> Files[(Filesystem upload root)]
    Flyway[Selected profile history and shared schema migrations] --> MySQL
```

UR III production serves the lightweight login, Compose shell, static resources and `/api/v1` from `https://ua-oms.com/` on the own VPS behind Traefik. The legacy Pages preview at `https://karatanov.github.io/oms/` calls that public API; it is not the production host. Render is not the UR III deployment target. The separately configured organizational profile has its own origin/database; see [deployment isolation](usif-deployment.md).

## Source modules

- `composeApp` contains navigation, localization, the API client and browser session integration. Production uses `-PrenderJsOnly :composeApp:jsBrowserProductionWebpack`: Kotlin/JS application code plus a Skiko WASM renderer. The property name is historical; it does not select a Render deployment. The separate Kotlin/Wasm target is optional.
- `server` contains Ktor routing, DTOs, services, repositories, Exposed table mappings, Flyway resources, security and local upload storage.
- `shared` is a small KMP library compiled for JVM, JS and Wasm. It is the extension point for future cross-platform domain code.

No Android or iOS application target is included in Phase 1. Mobile UI, offline synchronization and store signing are Phase 2 boundaries.

## Security and main flows

Login validates the user and creates an HTTP-only session cookie; the response can also carry a short-lived JWT. Browser transports support both cookie and tab-scoped Bearer authentication, with authorization headers restricted to the configured API. Every protected request re-resolves current user status and role. `401` means missing/invalid/inactive authentication; `403` means an authenticated role or PM project scope is insufficient. Cookie names and SameSite settings are profile-specific; see `Sessions.kt`.

Project managers are limited to projects assigned through `projects.manager_id`. Inspector can create/edit inspection content within backend permissions; Viewer is read-only. Guest is a limited anonymous session, not a persisted user: the UI opens Dashboard and allows Map, not the authenticated registries or Administration. Backend role/project checks remain authoritative even when a control is hidden.

Inspection/SIR state is `DRAFT -> PENDING_REVIEW -> COMPLETED`; a review rejection returns the report to `DRAFT` with a reason. Financial entries and XLS/XLSX import/export are limited to Admin and Project Manager. Documents and photos store metadata in MySQL and bytes under `OMS_UPLOAD_DIR`.

The UR III hierarchy is programme → subprojects → lot/part records. Programme facts use `programme_details`; monitoring/bilingual identifiers use `project_monitoring_details`; exact monetary snapshots use `project_amounts`. The current approved sources determine counts/statuses, not the counts from old seed migrations. Approximate settlement/oblast coordinates must not be presented as confirmed facility GPS.

## Historical imports and current refresh

Seed generators and migrations such as V38/V54/V55 describe historical bootstraps and targeted repairs. They are not the current refresh UI. Administrators now refresh approved procurement, subproject and payment datasets using their existing source/upload jobs, with validation/progress/cancellation. Procurement is read-only in the UI and its approved import replaces the registry atomically; failed source validation preserves the preceding dataset. UR III online-source schedules do not run for the isolated profile. Do not rerun old data-replacement migrations as routine maintenance.

## Startup and recovery

The public HTML login does not wait for Compose; background asset warming must not disable its fields. After authentication the server supplies `app.html`. If the session expires, that same URL can return HTML login: query-bearing recovery links must not redirect onto themselves. Startup failure presents an independent native recovery link with fresh JS/renderer URLs, preserving the route. Compose dismisses startup only after painting its shell; independent page datasets do not gate the whole application. Full Compose logout also displays its own localized login and policy/terms links.

## Deployment

Docker Compose runs MySQL and the integrated OMS image, with health-gated startup and separate persistent volumes for database and uploads. Flyway runs before repositories are used. Runtime secrets are environment values. Production TLS/reverse proxy and external backup scheduling are infrastructure responsibilities documented in the D11 report.
