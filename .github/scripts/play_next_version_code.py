"""Prints one above the highest versionCode Google Play has for the app, on any track.

Play rejects a bundle whose versionCode it already has, even one never released, so the
uploaded bundles and APKs count as well as the releases of every track. Opens an edit only to
read, and deletes it.

Usage: play_next_version_code.py <service_account.json> <package_name>
"""
import sys

from google.auth.transport.requests import AuthorizedSession
from google.oauth2 import service_account

API = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications"


def main(credentials_path: str, package_name: str) -> None:
    credentials = service_account.Credentials.from_service_account_file(
        credentials_path, scopes=["https://www.googleapis.com/auth/androidpublisher"]
    )
    session = AuthorizedSession(credentials)
    base = f"{API}/{package_name}/edits"

    response = session.post(base)
    if not response.ok:
        sys.exit(f"Could not open an edit on Google Play ({response.status_code}): {response.text}")
    edit_id = response.json()["id"]
    try:
        codes = [0]
        for bundle in get(session, f"{base}/{edit_id}/bundles").get("bundles", []):
            codes.append(int(bundle["versionCode"]))
        for apk in get(session, f"{base}/{edit_id}/apks").get("apks", []):
            codes.append(int(apk["versionCode"]))
        for track in get(session, f"{base}/{edit_id}/tracks").get("tracks", []):
            for release in track.get("releases", []):
                codes.extend(int(code) for code in release.get("versionCodes", []))
    finally:
        session.delete(f"{base}/{edit_id}")

    print(max(codes) + 1)


def get(session: AuthorizedSession, url: str) -> dict:
    response = session.get(url)
    if not response.ok:
        sys.exit(f"Google Play answered {response.status_code} for {url}: {response.text}")
    return response.json()


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
