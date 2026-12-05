"""Read native phone-login settings or enable delivery to Korea on the linked Firebase project."""
import argparse
import json
from pathlib import Path
import plistlib
import re
import subprocess
import sys
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import Request, urlopen

PROJECT = "wellnesscoach-agentic-ai"
BUNDLE = "com.wellnesscoach.mobile"
CONFIG = "https://identitytoolkit.googleapis.com/admin/v2/projects/" + PROJECT + "/config"
READ_CONFIG = CONFIG + "?" + urlencode({"fields":"signIn/phoneNumber/enabled,smsRegionConfig"})
IOS = "https://firebase.googleapis.com/v1beta1/projects/" + PROJECT + "/iosApps"


def fetch(token, url, body=None):
    request = Request(url, method="GET" if body is None else "PATCH",
                      headers={"Authorization":"Bearer " + token, "X-Goog-User-Project":PROJECT, "Content-Type":"application/json"},
                      data=None if body is None else json.dumps(body).encode())
    with urlopen(request, timeout=25) as reply:
        return json.load(reply)


def error_summary(error):
    if not isinstance(error, HTTPError):
        return str(error)
    try:
        details = json.load(error).get("error", {}).get("details", [])
    except (TypeError, ValueError):
        details = []
    fields = []
    for detail in details:
        if isinstance(detail, dict):
            fields.extend((detail.get("reason"), (detail.get("metadata") or {}).get("permission")))
    labels = [item for item in fields if isinstance(item,str) and re.fullmatch(r"[A-Za-z0-9._-]{1,100}",item)]
    return " ".join(["HTTP", str(error.code), *labels])


def korean_sms_update(config):
    changes, paths = {}, []
    if not config.get("signIn", {}).get("phoneNumber", {}).get("enabled", False):
        changes["signIn"] = {"phoneNumber":{"enabled":True}}
        paths.append("signIn.phoneNumber.enabled")
    policy = config.get("smsRegionConfig") or {}
    if "allowlistOnly" in policy or not policy:
        regions = policy.get("allowlistOnly", {}).get("allowedRegions", [])
        if "KR" not in regions:
            changes["smsRegionConfig"] = {"allowlistOnly":{"allowedRegions": sorted(set(regions) | {"KR"})}}
            paths.append("smsRegionConfig")
    elif "allowByDefault" in policy:
        regions = policy["allowByDefault"].get("disallowedRegions", [])
        if "KR" in regions:
            changes["smsRegionConfig"] = {"allowByDefault":{"disallowedRegions":[x for x in regions if x != "KR"]}}
            paths.append("smsRegionConfig")
    else:
        raise ValueError("Unrecognized SMS region policy. Review the Firebase console before changing it.")
    return changes, paths


def ios_id(token):
    page = ""
    while True:
        args = {"pageSize":100}
        if page:
            args["pageToken"] = page
        result = fetch(token, IOS+"?"+urlencode(args))
        for app in result.get("apps", []):
            if app.get("bundleId") == BUNDLE and app.get("state", "ACTIVE") == "ACTIVE":
                return app["appId"]
        page = result.get("nextPageToken")
        if not page:
            raise ValueError("No active iOS registration for " + BUNDLE)


def write_ios_config(app_id):
    if not isinstance(app_id, str) or not re.fullmatch(r"1:[0-9]+:ios:[0-9a-fA-F]+", app_id):
        raise ValueError("Unexpected Firebase iOS app ID")
    path = Path(__file__).resolve().parents[1] / "ios-app" / "FirebasePhone.local.xcconfig"
    scheme = "app-" + app_id.replace(":", "-")
    path.write_text(f"WELCO_FIREBASE_APP_ID = {app_id}\nWELCO_FIREBASE_CALLBACK_SCHEME = {scheme}\n", encoding="utf-8")
    print("Wrote the public iOS app ID to", path.name)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--enable-kr", action="store_true",
                        help="Enable phone sign-in and add Korea, preserving existing country settings")
    parser.add_argument("--write-ios-config", action="store_true", help="Write the registered public app ID for the local Xcode build")
    parser.add_argument("--from-plist", type=Path, help="Configure Xcode from the downloaded iOS app plist, offline")
    options = parser.parse_args()
    if options.from_plist:
        if options.enable_kr:
            parser.error("--from-plist is offline and cannot update the project")
        with options.from_plist.open("rb") as source:
            plist = plistlib.load(source)
        if plist.get("BUNDLE_ID") != BUNDLE or plist.get("PROJECT_ID") != PROJECT:
            parser.error("The iOS file belongs to a different registration.")
        write_ios_config(plist.get("GOOGLE_APP_ID"))
        return 0
    token = subprocess.check_output(["gcloud","auth","print-access-token"],text=True).strip()
    for name in ("ios", "phone"):
        try:
            if name == "ios":
                app_id = ios_id(token)
                print("Firebase iOS app ID:", app_id)
                if options.write_ios_config:
                    write_ios_config(app_id)
                continue
            config = fetch(token, READ_CONFIG)
            if options.enable_kr:
                changes, paths = korean_sms_update(config)
                if paths:
                    fetch(token, CONFIG + "?" + urlencode({"updateMask":",".join(paths)}), changes)
                    config = fetch(token, READ_CONFIG)
            _, paths = korean_sms_update(config)
            print("Firebase phone sign-in:", "enabled" if config.get("signIn",{}).get("phoneNumber",{}).get("enabled") else "disabled")
            print("Korea SMS routing:", "allowed" if "smsRegionConfig" not in paths else "not allowed")
        except (HTTPError, ValueError, OSError) as exc:
            print(name + " settings:", error_summary(exc), file=sys.stderr)
            if (name == "phone" and options.enable_kr) or (name == "ios" and options.write_ios_config):
                return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
