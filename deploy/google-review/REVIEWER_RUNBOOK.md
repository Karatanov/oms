# OMS Google review — draft operator and reviewer instructions

**Not yet ready to send.** DNS, public HTTPS and real Google consent/Picker are
not verified. Do not remove this notice or send credentials until the operator
has completed the release gates in [PRIVATE_STATUS.md](PRIVATE_STATUS.md).

## Access and scope

- Intended review site: `https://review.ua-oms.com` — a separate installation,
  not the production OMS website.
- OMS sign-in and Google authorization are different steps. Use the review-only
  OMS credentials supplied through the agreed private channel. Never use or
  share production/root credentials or a personal Google password.
- Use an independent Google test account that can access only the two synthetic
  workbooks below. File access and the private credential channel must be checked
  before the invitation is sent. No access expiry date has been assigned yet.
- The review flow requests `drive.file` for files explicitly selected with Picker.
  This scope can permit actions on selected files; OMS implements reading/import
  only and does not edit or delete the Google source workbooks. Do not describe
  the scope itself as read-only or claim production has already switched scopes.

## Demo sources and control totals

Select only these exact files, not similarly named production workbooks:

| Source | Google workbook | Expected review result |
| --- | --- | --- |
| Procurement | [OMS Review — Synthetic Procurement](https://docs.google.com/spreadsheets/d/1i83RlK0CfOsNtDeXS7-u2iUU8-yp_CxQfmgstoQyvXc/edit) | 3 contracts for fictional `DM08_01`: W 100000, TS 2000, CSC 3000 UAH; total 105000 UAH; 3 demo contract links |
| Payments | [OMS Review — Synthetic Payments](https://docs.google.com/spreadsheets/d/1KZeOJeTYqTheJJ1S197jHBubc4DnPuVwlj-vNojesqs/edit) | 4 monitoring rows (parent + W/TS/CSC) and 4 dated payments; 21000 UAH / 420 EUR paid |

Payment controls: works 20000 UAH, technical supervision 400 UAH,
engineer-consultant 600 UAH. Dashboard source E4 is 21000 UAH. The parent
monitoring row already aggregates component payments: **do not add it to the
W/TS/CSC rows again**. Reimport must replace records, not accumulate duplicates.

## Walkthrough after HTTPS is verified

1. Open the review site in a fresh browser profile. Confirm the synthetic-data
   banner and select English. Open Privacy Policy and Terms of Use, then return.
2. Sign in to OMS with the private review account. Open Procurement and choose
   the Google Drive refresh option. Read the replacement warning before proceeding.
3. Choose the approved Google test account. Show the actual consent screen in
   English. If unexpected broad Drive access is requested, stop and report it;
   do not revoke the production account's grant as a workaround.
4. In Picker, choose the synthetic procurement file above. Confirm the result
   contains 3 contracts and usable demo links. Reimport once and verify there
   are still 3 records and the same amounts.
5. Open Financial Monitoring and the UR III subproject-payment block. Run its
   Google refresh, selecting the synthetic payments file. Verify the controls
   above, then repeat once to check replacement rather than duplication.
6. Test cancellation at Google consent and at Picker. Selecting a wrong file,
   closing the dialog or using an expired attempt must not change either register.
   Record before/after totals. Real granted-ticket expiry remains a pending test.
7. Test the manual XLSX alternative using an exported copy of each demo source.
   A damaged payment XLSX should show the actionable validation message and keep
   the existing rows, payments and totals. A correct copy should still import.
8. Export the procurement and payment PDFs, log out and verify the sign-in page
   is restored. Record only this isolated site; never show passwords, tokens,
   keys, browser storage, Cloud credential dialogs or developer network payloads.

Button labels and final reviewer steps must be checked against the live HTTPS
interface before sending; these are preparation instructions, not a claim of
completed Google end-to-end testing. Local HTTP checks already covered the
manual imports and control totals, but do not substitute for steps 3–6.

## Short English recording narration — use only after the flow passes

> This is the isolated OMS review environment using synthetic data. Here are
> the privacy policy and terms. I sign into OMS with a test account. An
> administrator can import an approved workbook from Google Drive or upload an
> XLSX copy. I connect the Google test account, show the requested file-level
> permission, and select the synthetic procurement workbook in Google Picker.
> OMS imports three contracts. I repeat the same process for the payments
> workbook: four payments total twenty-one thousand hryvnias. Reimporting does
> not create duplicates. Cancelling leaves the registers unchanged. OMS reads
> the selected source workbooks; it does not edit or delete them. Finally, I log out.

Do not read an unverified claim aloud. If any result differs, stop, document the
actual result and correct the environment before recording or replying to Google.
