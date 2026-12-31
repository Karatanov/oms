# Private review installation — DNS pending

## Installed, not public

- Isolated directory: `/docker/oms-google-review`; image pinned to
  `sha-fa55d126642485bf09084d27c8f224167c7461b0`.
- A private candidate derived from that release is currently selected by
  `docker-compose.payment-xlsx-review.yml`:
  `oms-google-review:payment-xlsx-f5feed649d5b`. It replaces only the tested
  payment-workbook source class family. Production image/settings are unchanged;
  no registry publication or production workflow was triggered. Retain this
  overlay in review commands until a normal release includes the fix.
- Run Compose with `--env-file .env.prepared`. There is no default `.env`.
  Do not rerun `prepare.py`, regenerate secrets or repeat first-user bootstrap.
- The app and MySQL are healthy. Only host loopback `127.0.0.1:18083` is
  published. Traefik discovery remains disabled; no production network or
  volumes are attached. Scheduled source refreshes remain off.
- Separate OAuth client `OMS Review Web`, review callback and restricted
  `OMS Review Picker` key are installed. OAuth JSON is root-only at
  `/docker/review-secrets/google-oauth.json`. The explicitly named Compose
  secret target matches `/run/secrets/review-oauth.json` inside the app.
- A dedicated administrator was created through the existing isolated-only
  console bootstrap. Its random password is in the root-only server file
  `/docker/oms-google-review/review-admin.private.json`; never commit, print,
  email or put that file in a recording. No Google reviewer has been given access.
- A synthetic `URP-III` parent and fictional active `DM08_01` subproject now
  exist. Only the two synthetic workbooks linked in the README were imported.
  The fake subproject uses education/reconstruction for the demonstration.
  No production database, user, report or workbook was copied.

## Executed checks

These checks ran on the actual private installation, not just parser fixtures:

- Administrator login, signed secure host-only session cookie, anonymous API
  rejection, guest import rejection and mismatched-origin rejection.
- OAuth **start only** for both source types: dedicated review client/callback,
  PKCE S256, `drive.file` only and no-store responses. No Google grant/token
  exchange was performed.
- Additional real-HTTP rejection checks passed for both OAuth sources: missing
  or incorrect browser cookie, explicit cancellation and replay returned no
  import ticket. Fabricated Picker/import tickets exposed no credentials and
  started no replacement. Anonymous callback access, non-review origins and a
  tampered review JWT were rejected. Callback no-store, effective no-referrer,
  nonce CSP and framing restrictions were checked. Both complete business
  registers, payment totals and refresh timestamps remained unchanged.
  This does not establish real grant expiry or production-token interoperability.
- Native-Google-export XLSX manual import and repeated replacement: exactly
  3 contracts, 105000 UAH, all 3 demo contract links; exactly 4 payment rows,
  21000 UAH / 420 EUR. The payment summary is 20000 works + 400 TS + 600 CSC.
  Reimport did not add duplicate contracts or payments.
- Invalid XLSX files did not erase either existing review register.
  The payment-workbook opening failure is now normalized to validation before
  replacement. On the actual candidate, plain text, empty files, truncated XLSX,
  corrupt workbook XML and HTML masquerading as Excel all returned HTTP 400
  `VALIDATION_ERROR`, an actionable UA/EN message and an unchanged full snapshot
  (rows, dated payments, summary totals and refreshed timestamp). The asynchronous
  upload also failed with the friendly message without changing the snapshot.
  A valid upload afterward succeeded without duplicates or changed amounts.
- Direct Kotlin/JUnit compilation against the release passed 17 tests, including
  password-protected workbooks, valid XLS/XLSX, schema-specific validation and
  cached/persisted snapshot preservation. Full Gradle execution was attempted
  but failed before compilation with `Unable to establish loopback connection`;
  a normal full Gradle build is not claimed to have passed.
- Procurement and payment-monitoring PDF responses begin with a PDF signature.
- Real browser through a temporary loopback-only SSH tunnel: login homepage
  and policy links, guest Dashboard, UA/EN switching and logout. No browser
  console errors were observed. The test tab was closed after logout.
- Separate network, read-only dedicated OAuth mount, demo source links,
  noindex/robots and initially empty business tables were checked before seeding.
- The private app was restarted without recreating its image or restarting the
  review DB. Complete project, procurement and payment snapshots (including
  amounts and timestamps) matched afterward. The pre-restart review bearer and
  signed session cookie were accepted by the local API. This checks persistence,
  not public HTTPS browser-cookie behavior or Google-grant continuity.

The operational scripts used for these checks are root-only in the review
directory. `verify_private_review.py` is an **initial empty-installation**
check and must not be rerun unchanged now that demo records and an admin exist.
`exercise_private_review.py` intentionally replaces only the synthetic review
registers and checks the fixed known totals. Neither script uses a production URL.

## Repeatable pre-DNS checks

The repository includes two tools copied privately to the review directory:

```sh
python3 /docker/oms-google-review/check-google-review-access.py
python3 /docker/oms-google-review/check-google-review-readiness.py
```

- Access checks log into **review only**, exercise rejection/cancellation paths
  without exchanging a code with Google, and compare unchanged business data.
  Review login/audit bookkeeping may change. They never display credentials,
  tokens, cookies, authorization state or callback URLs.
- Readiness is read-only: local health, filesystem permissions, dedicated
  credentials/mount, fixed synthetic sources, isolation and Compose syntax.
  It does not start containers, enable routes, request certificates or change
  DNS. Exit `2` means local checks passed but DNS is pending; `1` blocks further
  action; `0` means the resolved addresses match, not that public TLS works.
  Unexpected addresses or an unconfigured AAAA result block the next step.
- Five unit tests cover missing, expected, duplicate, mixed/wrong and IPv6 DNS
  results. On the VPS the actual result is still `DNS: PENDING`.
- An explicit opt-in persistence check is also available:
  `python3 /docker/oms-google-review/check-google-review-restart.py --restart-review-app`.
  It restarts only the hardcoded private review app after checking its name,
  network, marker and loopback binding. Six guard tests reject non-review/public
  targets. It does not restart MySQL, recreate images or change volumes.

The [English reviewer runbook](REVIEWER_RUNBOOK.md) is a draft with exact demo
sources/control totals and a short narration. It has not been sent to Google.

## Remaining before Google review

1. DNS owner adds `A review -> 2.24.162.154`, without changing root, www, mail,
   nameservers or other records. No AAAA record until IPv6 is configured.
2. Check public DNS, then enable only the review HTTPS overlay:

   ```sh
   cd /docker/oms-google-review
   docker compose --env-file .env.prepared -f docker-compose.yml -f docker-compose.payment-xlsx-review.yml -f docker-compose.https.yml config --quiet
   docker compose --env-file .env.prepared -f docker-compose.yml -f docker-compose.payment-xlsx-review.yml -f docker-compose.https.yml up -d --no-deps review-app
   ```

3. Verify the certificate, HTTP redirect, secure cookie behavior and both
   administrator and guest login on `https://review.ua-oms.com` in a fresh browser.
   An HTTP loopback tunnel does **not** prove public HTTPS or OAuth callbacks.
4. Use an independent Google test account with access only to the two private
   synthetic workbooks. Do not revoke the production account's Google grant.
   Test real consent, Picker selection/cancellation/wrong workbook, expiry,
   token/ticket separation, replacement totals and manual XLSX fallback.
5. Set reviewer access expiry, agree a private credential-delivery channel and
   record the new English demonstration. Do not send the verification response
   draft or claim Google approval before these checks actually pass.

To disable public review routing without touching production, recreate only
`review-app` using the base Compose file, the private candidate overlay and the
same `.env.prepared`, omitting the HTTPS overlay.
Do not use `down -v`: the demo data need not be deleted to disable the route.
