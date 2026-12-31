# Isolated Google verification environment — prepared, not publicly deployed

The private VPS installation is now running on loopback with dedicated Google
credentials and synthetic data. See [the verified installation status](PRIVATE_STATUS.md)
before repeating setup: its administrator and database already exist. The
public HTTPS overlay is still disabled pending DNS and the external checks.

This is a **standalone** Compose project, not an overlay for `/docker/oms`.
Never point it at the production `.env`, DB, Docker network, uploads, OAuth JSON
or existing workbook snapshots. Never copy the production database for a demo.

## What is enforced

- New MySQL schema `oms_google_review`, independent Docker volume/network and
  application DB user. The existing empty-schema migrations run; UR III historical
  seed migrations and bundled payment fallback are not used.
- A separate JWT secret, signed host-only session cookie and uploads volume.
- Google review starts only with HTTPS origin, `drive.file`, two different
  synthetic workbook IDs and all three scheduled refresh jobs explicitly off.
  Known production workbook IDs and shared source/service-account overrides fail
  startup validation, before migrations connect.
- App listens on host loopback port 18083 only. No Traefik discovery, public
  listener, DNS entry, TLS certificate, reviewer account or default password is
  created by this file. Pages show a demo banner and noindex; robots disallows all.

## Remaining prerequisites (not done by this commit)

1. The owner approved `https://review.ua-oms.com`. DNS access is still pending.
   Send [this A-record request](DNS_REQUEST.md) to the DNS owner. Do not substitute
   an unrelated third-party domain or change the production root record.
2. Prepare two synthetic Google workbooks, preserving the **schema** of procurement
   and payment sheets but not their real records, financials, hyperlinks or users.
   Use a test code such as `DM08_01` and `DM08_01_W`, fictional organizations and
   small known totals. Procurement requires at least one valid demo contract link.
   A raw copy of a live workbook is not a safe demo.
   These private workbooks have now been created in the owner's `ChatGPT` folder:
   [procurement](https://docs.google.com/spreadsheets/d/1i83RlK0CfOsNtDeXS7-u2iUU8-yp_CxQfmgstoQyvXc)
   and [payments](https://docs.google.com/spreadsheets/d/1KZeOJeTYqTheJJ1S197jHBubc4DnPuVwlj-vNojesqs).
   Controls: 3 contracts, gross 105000 UAH, approved EIB 84000 UAH / 1680 EUR;
   4 dated payments, 21000 UAH / 420 EUR; payment dashboard E4 = 21000 UAH.
   Both local workbooks and the native Google XLSX exports passed the release
   parsers in a network-disabled, read-only container with no database mounts.
   This does not prove a Google OAuth import or replacement transaction.
3. Configure a dedicated OAuth web client and restricted browser key for that
   exact origin in the same Google project. Add only the exact review callback,
   and referrers for that origin plus `https://docs.google.com/*`. These credential
   changes need explicit owner confirmation. The current production key does
   **not** permit a review origin; do not broaden it silently.
   Use an independent Google test account with access only to the synthetic
   workbooks; do not revoke the production account's existing OMS grant merely
   to resolve an old broad-scope token during a demo.
4. Put the review OAuth JSON outside Git and restrict host access. Generate
   independent DB/JWT secrets. Configure these Compose input variables in a
   private `.env` in a directory such as `/docker/oms-google-review`, not `/docker/oms`:

   `python3 prepare.py <full-image-revision>` creates `.env.prepared` with fresh
   DB/JWT values and the demo source IDs, mode 0600. It refuses overwrites, leaves
   the Picker key blank and does not create `.env`, credentials or services.
   Complete dedicated OAuth/Picker configuration privately before activation.

   ```dotenv
   REVIEW_IMAGE_TAG=sha-<full-commit-with-review-support>
   REVIEW_PUBLIC_ORIGIN=https://review.ua-oms.com
   REVIEW_DATABASE_PASSWORD=<independent-random-value>
   REVIEW_JWT_SECRET=<independent-random-32-plus-characters>
   REVIEW_GOOGLE_PICKER_API_KEY=<restricted-review-browser-key>
   REVIEW_GOOGLE_PICKER_APP_ID=577716690911
   REVIEW_OAUTH_CLIENT_FILE=/docker/review-secrets/google-oauth.json
   REVIEW_PROCUREMENT_FILE_ID=<synthetic-procurement-workbook-id>
   REVIEW_PAYMENTS_FILE_ID=<synthetic-payments-workbook-id>
   ```

5. Validate with `docker compose --project-name oms-google-review config --quiet`
   (do not print resolved secrets), then start **only this** stack. Check `/ready`
   over loopback and verify all business tables start empty. Do not supply the
   published production image before it includes review support.
6. After checking isolation, run the existing interactive first-user bootstrap:

   ```sh
   docker compose --env-file .env.prepared exec review-app java -cp '/opt/oms/lib/*' oms.urp3.config.BootstrapAdminKt
   ```

   This refuses production and requires an empty user registry. Set a strong
   unique password privately, not in shell arguments, Git, chat or video.
   Create the demo parent project (`URP-III`) through the app before procurement
   import. No privileged account has been provisioned by this commit.
7. Configure TLS routing to the review instance only after approval and validate
   cookie/token separation from production. Keep reviewer credentials private,
   set an access end date, remove access after review and retain no live data.

   The optional `docker-compose.https.yml` is prepared but **not activated**.
   It uses the existing host-network Traefik and its Let's Encrypt HTTP challenge;
   no extra proxy or production-network connection is needed. After all private
   checks and DNS are complete, explicitly opt in with:

   ```sh
   docker compose -f docker-compose.yml -f docker-compose.https.yml config --quiet
   docker compose -f docker-compose.yml -f docker-compose.https.yml up -d review-app
   ```

   Until then, use only the base file (Traefik disabled). Keep nameserver, root,
   www and mail routing unchanged. A DNS A record alone is not a working HTTPS app.

## Validation and video acceptance

- Fresh browser login; English consent actually requests `drive.file` only.
- Picker cancel, wrong workbook and expired attempt do not replace any records.
- Selecting each **demo** workbook imports into review tables only; compare
  known before/after totals; verify XLSX manual fallback.
- Reusing a ticket or a production cookie/JWT fails; logging out closes access.
- Review pages expose demo workbook links in the banner and procurement import
  help; verify these IDs match the server's review configuration. The backend,
  not these display links, determines the allowed import source.
- Record only after the real flow works. No end-to-end Google or public-review
  test has yet been executed; mocks and compilation are not evidence of it.

## Production key preparation

The production key already exists in Google Cloud. Its value has **not** been
installed on VPS and must never be committed. A privileged operator can put
`OMS_GOOGLE_PICKER_API_KEY` and `OMS_GOOGLE_PICKER_APP_ID=577716690911` in the
private production `.env` while retaining `OMS_GOOGLE_DRIVE_MODE=direct`.
Update the Google overlay from Git first; validate Compose without displaying
the resolved environment. No restart/cutover is required just to stage values.
Only activate Picker after the separate review tests and coordinated scope switch.
