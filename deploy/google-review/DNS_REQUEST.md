# DNS request for the approved review site

Please add a **new** DNS record for `ua-oms.com` in the authoritative DNS zone:

| Type | Name / Host | Value | TTL |
| --- | --- | --- | --- |
| A | review | 2.24.162.154 | 300 seconds or Default |

Some providers expect the full name `review.ua-oms.com` instead of `review`.
Do not replace the root (`@`), `www`, mail, TXT or existing nameserver records.
Do not add an AAAA record for `review`: IPv6 routing/TLS has not been configured.
If the provider has a proxy switch, use DNS-only for the initial HTTPS check.

The previous Google ownership TXT record at `@` is a separate request and is
still required; the A record does not confirm root-domain ownership in Google.
Adding DNS alone does not make the review app available. The owner must first
complete demo-only OAuth/data configuration, then opt in to the HTTPS overlay.

Suggested message:

> Dear Pawel, please also add a new A record for **review.ua-oms.com**, pointing
> to **2.24.162.154** (Host: **review**, TTL: **300** or default). Please keep all
> existing records unchanged and do not add an IPv6/AAAA record for this host.
> This will be an isolated OMS test environment for Google verification, using
> synthetic data only. Please let me know once the record is saved. Thank you!
