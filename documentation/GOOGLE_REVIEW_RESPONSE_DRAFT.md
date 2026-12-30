# Google verification response — draft, not sent

Reply in the existing `[Action Needed] Your Google APIs Verification Request`
thread. Never send this document with placeholders or claim the pending items
below are complete. Credentials must be communicated through a private channel,
not this repository, a public video or its description.

## Before sending

- [ ] Domain property is verified by the required project-owner account via DNS.
- [ ] Public homepage and policy URLs match the Console exactly.
- [ ] The intended scope is registered and the running flow actually requests it.
- [ ] Google Picker imports both synthetic workbook types in the isolated site.
- [ ] Reviewer origin, account, workbook access and expiry are tested independently.
- [ ] English video shows the same flow with readable consent and no secrets.
- [ ] No claim of encryption at rest, CASA compliance or Google approval is made
      without evidence. If restricted scope is retained, follow Google's requested
      assurance level rather than claiming Picker alone completes verification.

## Draft body (complete the checklist first)

Dear Google API OAuth Verification Team,

Thank you for your guidance regarding project `oval-blend-512511-m7`.

We have reviewed the application requirements and updated the public application
description and disclosures:

- Homepage: https://ua-oms.com/
- Privacy policy: https://ua-oms.com/privacy.html
- Terms of use: https://ua-oms.com/terms.html

[INSERT VERIFIED DOMAIN OWNERSHIP RESULT AND ACCOUNT/PROJECT RELATIONSHIP.]

[DESCRIBE ONLY THE SCOPE AND IMPORT FLOW ACTUALLY CONFIGURED AND TESTED. Explain
that an OMS administrator selects an approved workbook; OMS reads its data to
replace the relevant register and does not modify/delete the source workbook.
The manual XLSX alternative remains available.]

English end-to-end demonstration: [NEW VERIFIED VIDEO URL]

Reviewer environment: [TESTED ISOLATED HTTPS URL]
Reviewer instructions: [EXACT STEPS, WORKBOOK NAMES AND EXPECTED RESULTS]
Reviewer credentials: [PROVIDE PRIVATELY USING THE AGREED CHANNEL]
Access expiry: [DATE AND REMOVAL PLAN]

The reviewer environment uses synthetic data and a separate database; the test
account has no access to the production OMS database.

Please let us know if any additional evidence or assurance assessment is
required for the final configured scope set.

Kind regards,
Oleksandr Karatanov
