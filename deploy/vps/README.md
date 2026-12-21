# UR III OMS VPS deployment

This Compose file is intended for `/docker/oms` on the production VPS. It uses
MySQL 8.4, named volumes `oms-mysql-data` and `oms-uploads`, and exposes no
database or application ports to the Internet. Traefik discovers the OMS
container through Docker labels and routes `https://ua-oms.com` to port 8080
inside the private `oms-internal` network.

Before the first `docker compose up`, copy `.env.example` to `.env`, generate
unique values for all secret placeholders, and restrict the file to mode 0600.
The image must be pulled from GHCR after the corresponding GitHub Actions image
workflow succeeds.

## Local country lookup

The image includes the pinned DB-IP Country Lite MMDB specified in
`deploy/geoip/source.json`, verified before installation. Visitor addresses are
looked up locally; no visitor-IP request is sent to a geolocation API. The admin
traffic card displays database availability/build date and DB-IP attribution.
Private/unknown addresses have no country, and country does not imply VPN use.

`OMS_GEOIP_DATABASE` can override the image database path. Update the source
release URL and gzip SHA256, run `deploy/geoip/download.py` and its tests, and
rebuild/redeploy to publish a newer database. Existing data are not downloaded
at application startup. Do not overwrite a mapped database in place.

For the unexposed Docker/Traefik bridge, `OMS_TRUSTED_PROXY_CIDRS` defaults in
the image to RFC1918/IPv6 unique-local networks. The resolver ignores forwarded
headers from other peers and walks a valid XFF chain from the right to the first
untrusted address; arbitrary caller-supplied leftmost values cannot win. Set a
narrower comma-separated list of actual proxy CIDRs where possible. Set it empty
for a directly exposed backend. Additional public CDN proxies are **not** trusted
automatically: configure their verified ranges if the domain later uses a CDN.
Historical logs containing only an internal proxy address cannot be repaired.

The database and reader licenses are documented in `deploy/geoip/NOTICE.txt`.
DB-IP Lite is approximate and its monthly releases are not automatically bumped.

## Local VPN indications

The image packages only the known-VPN IPv4 and IPv6 lists from
[X4BNet/lists_vpn](https://github.com/X4BNet/lists_vpn), not its broader
datacenter lists. The immutable source revision, snapshot date and SHA256
checksums are in `deploy/vpn/source.json`. `deploy/vpn/download.py` validates
both families and installs an atomic, normalized snapshot during image build.
No per-user network request, additional account, API key or runtime download is
needed. No new runtime dependency or database migration is introduced.

`OMS_VPN_DATABASE` optionally overrides `/opt/oms/vpn/networks.txt`. Lists are
loaded once when an administrator opens traffic statistics; lookups use an
in-memory interval index on the IO dispatcher, not the login path. True is only
an indication of a known VPN network; false means no list match, not "no VPN".
This dataset does not cover all VPNs, proxies or Tor nodes. Private/invalid IPs
and missing/corrupt/future-dated/over-90-day-old snapshots return unknown. A
failure never prevents login. The UI displays the snapshot date and status.
Logged historical IPs are checked against the current snapshot, not historical
VPN attribution. Old internal proxy addresses cannot be reconstructed.

For updates, inspect the source changes and license, choose an immutable
revision, download both `output/vpn/ipv4.txt` and `ipv6.txt`, update revision,
snapshot date and SHA256 in `source.json`, and run downloader/Kotlin tests before
rebuilding and deploying. Monthly review is recommended; the pinned source is
not silently auto-updated. Restart/redeploy after replacing the file.
Attribution and redistribution licenses are retained in `deploy/vpn/NOTICE.txt`
(X4BNet MIT; upstream IPLocate ASN data CC BY-SA 4.0). Normalization only merges
equivalent address ranges. The source manifest/notices remain inside the image.

## Automatic production deployment


`Publish OMS container` deploys each successful `master` build automatically
using its immutable `sha-<commit>` tag. The repository must define these
Actions secrets:

- `VPS_SSH_PRIVATE_KEY`: the private key authorized for the production host;
- `VPS_SSH_KNOWN_HOSTS`: the pinned `known_hosts` entry for the production host.

The workflow uses its short-lived `GITHUB_TOKEN` to pull the private image, so
no permanent GHCR token is stored on the VPS. `deploy.sh` waits for the new
container to become healthy, verifies its revision label, and restores the
previous `.env` and container if deployment fails. The public HTTPS health
endpoint is checked before the workflow succeeds.
