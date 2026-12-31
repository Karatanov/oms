# Google OAuth verification follow-up — 30 December 2026

This checklist records implementation and blockers, not a declaration of compliance.
Never include passwords, OAuth secrets or reviewer credentials in this repository.

## Current status — private review running, public DNS pending

The owner-authorized review OAuth client/key are installed on an isolated,
loopback-only VPS stack. A separate administrator and synthetic registers exist.
Manual imports, failure preservation, PDF responses, local OAuth rejection paths
and app-restart persistence have been checked on that stack. No Google reviewer
has been given access, and real consent/Picker, public HTTPS, domain ownership
and the new English video are still pending. Production credentials, scopes,
settings and data were not changed during this review preparation.

Use [the current installation status](../deploy/google-review/PRIVATE_STATUS.md)
and [the draft reviewer runbook](../deploy/google-review/REVIEWER_RUNBOOK.md).
The older checkpoints below are historical, not the current provisioning state.

## Prepared in source

- Public unauthenticated UA/EN homepage description identifies OMS functionality,
  Google imports and the manual alternative. The homepage policy link resolves
  to the exact configured `https://ua-oms.com/privacy.html` (no language fragment).
- Privacy disclosures describe actual TLS, access controls, transient OAuth
  state/tickets, both approved workbook types and the different token exposure
  in direct versus opt-in Picker mode. No unverified at-rest encryption,
  automatic deletion or security certification is asserted.
- Opt-in per-file Picker flow retains existing direct mode until coordinated
  activation. The server checks the user/browser-bound grant, target register,
  selected approved workbook and scope. Existing broad tokens cannot be
  returned as per-file tokens. Cancellation never initiates replacement.
- Local and CI regression coverage accompanies the change. Production deployment
  and real Google consent/file import require separate evidence.

## Confirmed Cloud configuration

- With explicit owner confirmation (including Google APIs terms), Google Picker
  API was enabled in project `oval-blend-512511-m7` (number `577716690911`).
- Created `OMS Picker — ua-oms.com`, resource ID
  `2a47d1bf-f7b9-4333-9e3b-41b24a684326`. Reopened the key detail page and
  verified persisted restrictions: Websites; `https://ua-oms.com/*` and
  `https://docs.google.com/*`; Google Picker API and Google Drive API only.
  No service-account binding or unrelated API access was added.
- The key value is not recorded here or committed. The key remains managed in
  Google Cloud. No production environment value or OAuth scope was changed;
  creation of this key alone does not activate Picker in OMS.
- Separately, `OMS Review Web` uses only `https://review.ua-oms.com` and its
  exact `/api/v1/auth/google/callback` redirect. `OMS Review Picker` is limited
  to `https://review.ua-oms.com/*`, `https://docs.google.com/*`, Drive and Picker
  APIs. Both are installed only on review. The working OAuth client was not edited.

## Confirmed external blockers

- Search Console, signed in as `karatanov@gmail.com`, reports no access to the
  `sc-domain:ua-oms.com` resource. This does not prove that no other owner has
  verified it. Confirm ownership via the correct owner's DNS TXT workflow and
  verify that the same account has the required Google Cloud ownership role.
  The prior URL-prefix property is not evidence of this requested Domain property.
- Search Console's DNS TXT challenge was obtained, but the current Hostinger
  account displays "No domains to manage yet" in DNS Zone Editor. No DNS record
  was changed. The owner must sign in to the account managing the actual zone;
  do not replace nameservers or unrelated records to work around missing access.
- The private review environment/account and synthetic workbooks are provisioned,
  but the DNS A record and public HTTPS are not. Before handing over access,
  validate the complete Google flow, agree a private credential-delivery channel
  and set an expiry/removal plan. Never provide production admin credentials or
  clone live private records into the demo.
- The submitted video predates Picker. It is not evidence of the new flow.
  An accessible MP4/upload is needed for frame-by-frame video-tool review; do
  not guess that unrelated local raw recordings equal the published edit.

## Remaining order

1. Complete domain ownership using the actual DNS-zone owner's account. Limited
   API-key creation and enabling Picker API are complete, not production rollout.
2. Activate review HTTPS after its DNS A record is present; validate the complete
   new flow and private reviewer access there. The isolated stack already exists.
3. Coordinate Cloud scopes and rollout; keep manual XLSX available throughout.
4. Record/review a matching English consent + Picker + import demo.
5. Reply in the existing Google verification email thread with verified facts,
   public URLs, the video and secure reviewer instructions. Do not submit a
   completion claim while any item above is still outstanding.

For configuration and cutover details see [Google Drive setup](google-drive-procurement.md).
CASA is not ordered automatically. If restricted scopes remain, wait for
Google's assurance-level instructions; per-file scope alone does not certify
the rest of the application.

## Historical implementation checkpoints

These capture earlier preparation stages. For the running review installation,
its candidate overlay and completed HTTP/browser checks, use the status linked above.

### Follow-up preparation

- Confirmed all CI workflows for `194a2539` and `90329117` succeeded. Public
  `/version` reports `903291174682`; the VPS container is healthy. Homepage,
  policy, terms and `google-picker.js` return HTTP 200 with the expected content.
- Prepared a default-off review configuration, separate empty-schema Compose
  stack, demo-only source IDs, signed review sessions and noindex pages. See
  [isolated review setup](../deploy/google-review/README.md).
- Nine focused Kotlin/JUnit checks passed, including rejection of production
  storage/origins/workbooks and automatic source jobs. The offline Compose and
  Python page checks passed. Full local Gradle is still blocked by loopback.
- Added a disposable-image review startup test to CI; it has not yet run locally
  because the local Docker daemon is unavailable. It uses fake Google values and
  must not be described as an actual Google consent/import test.
- Copied only the review Compose file and instructions into the new root-owned
  `/docker/oms-google-review` directory on VPS (0700; files 0600). No `.env`,
  containers, public route, accounts or database were created there.
- Latest local checks: 25 Node tests, 9 focused Kotlin/JUnit tests, 2 Python page
  tests and Chrome desktop/mobile public-page checks passed. Both full server
  tests and frontend production Gradle commands stop before compilation on the
  same local loopback error; CI is the full-build authority for this revision.
- No production database/registry records, OAuth scopes or live import mode were
  changed. The browser key remains in Cloud, not yet installed into the private
  VPS environment. No reviewer administrator or public test endpoint was created.
- [Response draft](GOOGLE_REVIEW_RESPONSE_DRAFT.md) is prepared but not sent.

### Approved hostname and synthetic sources

- Owner approved `review.ua-oms.com`. The required new DNS record is documented
  in [the DNS request](../deploy/google-review/DNS_REQUEST.md). HTTPS routing is
  an opt-in overlay; it has not been enabled and no certificate is claimed.
- Both demo workbooks were created from scratch with Artifact Tool, converted
  to native Google Sheets in the owner's ChatGPT folder, and read back through
  the connector. Missing date cells from the initial OOXML date representation
  were repaired with numeric date cells and verified; the generator now emits
  POI-compatible numeric dates. No source records were copied from live books.
- Both native Google exports pass the actual release parsers in a read-only,
  network-disabled container, with all demo totals and dates checked. All five
  sheets were visually checked through the native XLSX export because browser
  tabs could not attach. Actual Google OAuth/Picker import is still untested.
- Fixed the authenticated procurement native-Sheets export path: alt=media
  errors can use Google API XLSX export with the same token and no redirects,
  instead of immediately losing private-file access through a public URL.
  Six focused Kotlin/JUnit download checks passed, including the authenticated
  native export, custom-source credential isolation and unchanged XLSX download.
- HTTPS Compose merge checks, inactive-settings tests and 19 Node regression
  checks passed. No certificate or public route has been activated. The review
  hostname's Google Cloud credentials remain a separate required setup step.
- Dedicated review OAuth client/key and reviewer access are still outstanding.
  No production scope/registry/database change or Google verification reply was
  made as part of this preparation.

- 22 Node regression tests passed (Picker, OAuth popup protections, public
  disclosures, packaging and documentation contracts).
- Six focused Kotlin/JUnit OAuth tests compiled and passed using the cached
  compiler. This is not a substitute for the full server build.
- Real Chrome checked the public UA/EN homepage and policy at desktop and mobile
  sizes, including no pre-consent Google requests and no language-button overlap.
- The complete Gradle server test command could not start compilation locally:
  `Unable to establish loopback connection`. Full CI compilation remains required.
- Actual Google consent, Picker selection and registry import have not been
  tested end-to-end: the required external configuration is still absent.
