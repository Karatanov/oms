"""Create private, inactive review settings. Never start containers or touch production."""
import os
import re
import secrets
import sys
from pathlib import Path


def prepare(directory, revision):
    directory = Path(directory).resolve()
    if directory.name != "oms-google-review" or not re.fullmatch(r"[a-f0-9]{40}", revision):
        raise ValueError("Expected isolated review directory and immutable revision")
    directory.mkdir(mode=0o700, parents=False, exist_ok=True)
    target = directory / ".env.prepared"
    values = {
        "REVIEW_IMAGE_TAG": "sha-" + revision,
        "REVIEW_PUBLIC_ORIGIN": "https://review.ua-oms.com",
        "REVIEW_DATABASE_PASSWORD": secrets.token_hex(32),
        "REVIEW_JWT_SECRET": secrets.token_hex(48),
        "REVIEW_GOOGLE_PICKER_API_KEY": "",
        "REVIEW_GOOGLE_PICKER_APP_ID": "577716690911",
        "REVIEW_OAUTH_CLIENT_FILE": "/docker/review-secrets/google-oauth.json",
        "REVIEW_PROCUREMENT_FILE_ID": "1i83RlK0CfOsNtDeXS7-u2iUU8-yp_CxQfmgstoQyvXc",
        "REVIEW_PAYMENTS_FILE_ID": "1KZeOJeTYqTheJJ1S197jHBubc4DnPuVwlj-vNojesqs",
    }
    # Exclusive creation: retries must not silently rotate a database password.
    with os.fdopen(os.open(target, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "w", encoding="utf-8", newline="\n") as stream:
        stream.write("# INACTIVE. Dedicated Google credentials, DNS/TLS and validation are still required.\n")
        stream.write("\n".join(f"{name}={value}" for name, value in values.items()) + "\n")
    return target


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("Usage: prepare.py <full-immutable-image-revision>")
    prepare(Path(__file__).parent, sys.argv[1])
    print("Created inactive .env.prepared; no credentials printed and no services started.")
