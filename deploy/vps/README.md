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
