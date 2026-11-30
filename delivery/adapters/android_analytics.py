"""Configure Firebase for Android releases and verify the resources in a Play bundle."""

import argparse
import json
import subprocess
import sys
import tempfile
from pathlib import Path

from delivery.agents import config

PACKAGE = config()["package"]
PROJECT_ID = "chess-tournament-manager-cea30"
APP_ID = "1:17775979634:android:bb7cb64fa5abd271afa6eb"


def configure(root, payload):
    if not payload.strip():
        raise ValueError("Missing Firebase Android release configuration")
    try:
        document = json.loads(payload)
        project = document["project_info"]
        (client,) = (
            entry
            for entry in document["client"]
            if entry.get("client_info", {}).get("android_client_info", {}).get("package_name") == PACKAGE
        )
        valid = (
            project["project_id"] == PROJECT_ID
            and project["project_number"] == APP_ID.split(":")[1]
            and client["client_info"]["mobilesdk_app_id"] == APP_ID
            and any(key.get("current_key", "").startswith("AIza") for key in client["api_key"])
        )
    except (AttributeError, KeyError, TypeError, ValueError):
        valid = False
    if not valid:
        raise ValueError(f"Expected the Firebase Android client for {PACKAGE} in {PROJECT_ID}")

    target = root / "app/src/release/google-services.json"
    target.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=target.parent) as staging:
        staged = Path(staging) / target.name
        staged.touch(mode=0o600)
        staged.write_text(payload, encoding="utf-8")
        staged.replace(target)


def verify(bundle, bundletool):
    dump = ["java", "-jar", str(bundletool), "dump"]
    bundle_arg = f"--bundle={bundle}"
    package = subprocess.check_output(
        [*dump, "manifest", bundle_arg, "--xpath=/manifest/@package"], text=True
    ).strip()
    if package != PACKAGE:
        raise ValueError(f"Expected {PACKAGE} in the release bundle")

    for name, value in {"project_id": PROJECT_ID, "google_app_id": APP_ID}.items():
        listing = subprocess.check_output(
            [*dump, "resources", bundle_arg, f"--resource=string/{name}", "--values"],
            text=True,
        )
        # bundletool groups resource values by package and indents each configuration.
        package_listing = listing.partition(f"Package '{PACKAGE}':\n")[2]
        package_listing = package_listing.split("\nPackage '", 1)[0]
        rows = [line.strip() for line in package_listing.splitlines() if line.startswith("\t")]
        expected = f'[STR] "{value}"'
        if f"(default) - {expected}" not in rows or any(
            row.partition(" - ")[2] != expected for row in rows
        ):
            raise ValueError(f"Release bundle has missing or incorrect Firebase {name}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("configure", help="Read the Firebase Android JSON from stdin").add_argument(
        "root", type=Path
    )
    check = commands.add_parser("verify", help="Check the packaged Firebase Android resources")
    check.add_argument("bundle", type=Path)
    check.add_argument("--bundletool", type=Path, required=True)
    args = parser.parse_args()
    try:
        if args.command == "configure":
            configure(args.root, sys.stdin.read())
        else:
            verify(args.bundle, args.bundletool)
            print("Verified the package and Firebase Analytics identifiers in the release bundle.")
    except (OSError, ValueError, subprocess.CalledProcessError) as error:
        sys.exit(str(error))
