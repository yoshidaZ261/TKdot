#!/usr/bin/env python3
"""Publish a verified APK via the Cloudflare R2 REST API. No deletion unless explicitly enabled."""
import argparse
import datetime as dt
import hashlib
import json
import os
from pathlib import Path
import re
import sys
from urllib.error import HTTPError
from urllib.parse import quote, urlencode
from urllib.request import Request, build_opener, HTTPRedirectHandler

LEGACY_ID = "ai-twitter"
MAX_APK_BYTES = 300_000_000
KEEP = 3
UTC = dt.timezone.utc
APK_TYPE = "application/vnd.android.package-archive"


def app_id(value):
    if not isinstance(value, str) or len(value) > 64 or not re.fullmatch(r"[a-z0-9]+(?:-[a-z0-9]+)*", value):
        raise ValueError("Invalid app id")
    return value


def filenames(app, name):
    return isinstance(name, str) and len(name) <= 200 and name.startswith(app + "-") and ".." not in name and bool(re.fullmatch(r"[A-Za-z0-9._-]+\.apk", name))


def storage_paths(app):
    app_id(app)
    root = "" if app == LEGACY_ID else f"apps/{app}/"
    return root + "releases.json", root + "releases/"


def download_url(app, file):
    return "/apk/" + ("" if app == LEGACY_ID else app + "/") + file


def as_time(value):
    if not isinstance(value, str):
        raise ValueError("Invalid timestamp")
    t = dt.datetime.fromisoformat(value.replace("Z", "+00:00"))
    if t.tzinfo is None:
        raise ValueError("Timestamp must include timezone")
    return t.astimezone(UTC)


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


class R2:
    def __init__(self, account, bucket, token):
        if not re.fullmatch(r"[a-fA-F0-9]{32}", account or ""):
            raise ValueError("Invalid or missing Cloudflare account ID")
        if not re.fullmatch(r"[a-z0-9][a-z0-9-]{1,62}[a-z0-9]", bucket or "") or not token:
            raise ValueError("Invalid bucket or missing Cloudflare token")
        self.base = f"https://api.cloudflare.com/client/v4/accounts/{account}/r2/buckets/{bucket}/objects"
        self.token = token
        self.opener = build_opener(NoRedirect())

    def request(self, method, key=None, body=None, content_type=None, query=None, missing_ok=False):
        url = self.base + ("/" + quote(key, safe="") if key is not None else "")
        if query:
            url += "?" + urlencode(query)
        headers = {"Authorization": "Bearer " + self.token}
        if content_type:
            headers["Content-Type"] = content_type
        try:
            with self.opener.open(Request(url, data=body, headers=headers, method=method), timeout=180) as response:
                return response.read()
        except HTTPError as error:
            if missing_ok and error.code == 404:
                return None
            # Never print authorization headers or server response bodies.
            raise RuntimeError(f"R2 {method} failed with HTTP {error.code}") from None

    @staticmethod
    def success(raw):
        result = json.loads(raw)
        if not isinstance(result, dict) or result.get("success") is not True:
            raise RuntimeError("R2 API reported failure")
        return result

    def get(self, key):
        return self.request("GET", key, missing_ok=True)

    def put(self, key, body, content_type):
        self.success(self.request("PUT", key, body, content_type))

    def list(self, prefix):
        cursor = None
        seen = set()
        while True:
            query = {"prefix": prefix, "per_page": 1000}
            if cursor:
                query["cursor"] = cursor
            data = self.success(self.request("GET", query=query))
            objects = data.get("result")
            info = data.get("result_info")
            if not isinstance(objects, list) or not isinstance(info, dict) or not isinstance(info.get("is_truncated"), bool):
                raise RuntimeError("Unexpected R2 list response; no cleanup performed")
            yield from objects
            if not info["is_truncated"]:
                return
            cursor = info.get("cursor")
            if not isinstance(cursor, str) or not cursor or cursor in seen:
                raise RuntimeError("Invalid R2 pagination; no cleanup performed")
            seen.add(cursor)

    def delete(self, key):
        self.success(self.request("DELETE", key))


def read_manifest(store, app):
    manifest_key, _ = storage_paths(app)
    raw = store.get(manifest_key)
    if raw is None:
        return []
    data = json.loads(raw)
    if not isinstance(data, dict) or not isinstance(data.get("releases"), list):
        raise ValueError("Invalid existing manifest; refusing to overwrite it")
    entries = []
    seen = set()
    for entry in data["releases"]:
        if (not isinstance(entry, dict) or not filenames(app, entry.get("fileName"))
                or type(entry.get("buildNumber")) is not int or entry["buildNumber"] <= 0
                or type(entry.get("sizeBytes")) is not int or entry["sizeBytes"] <= 0
                or not isinstance(entry.get("versionName"), str)):
            raise ValueError("Invalid existing release; refusing to overwrite manifest")
        as_time(entry.get("builtAt"))
        if entry["fileName"] in seen:
            raise ValueError("Duplicate existing release; refusing to overwrite manifest")
        seen.add(entry["fileName"])
        entries.append({**entry, "url": download_url(app, entry["fileName"])})
    return entries


def cleanup_candidates(app, entries, objects, now):
    # Preserve the newest three and avoid recently-uploaded or concurrently published objects.
    # Only delete APK names generated by this publisher (or the legacy AiTwitter publisher).
    if len(entries) < KEEP:
        return []
    _, prefix = storage_paths(app)
    kept = {prefix + e["fileName"] for e in entries}
    oldest = min(e["buildNumber"] for e in entries)
    pattern = re.compile(re.escape(app) + r"-[A-Za-z0-9._-]+-build([1-9][0-9]*)(?:-a[1-9][0-9]*)?-[a-f0-9]{7,64}\.apk")
    candidates = []
    for obj in objects:
        if not isinstance(obj, dict):
            raise ValueError("Invalid R2 object list")
        key = obj.get("key")
        if not isinstance(key, str) or not key.startswith(prefix) or key in kept:
            continue
        name = key[len(prefix):]
        match = pattern.fullmatch(name)
        if not filenames(app, name) or not match or int(match.group(1)) > oldest:
            continue
        if now - as_time(obj.get("last_modified")) < dt.timedelta(hours=24):
            continue
        candidates.append(key)
    return sorted(set(candidates))


def publish(store, app, apk, version, build, commit, attempt, signed, apply_prune=False, now=None):
    app_id(app)
    if not isinstance(version, str) or not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]{0,63}", version) or ".." in version:
        raise ValueError("Invalid version (use a filename-safe version name)")
    if build < 1 or attempt < 1 or not re.fullmatch(r"[a-f0-9]{7,64}", commit):
        raise ValueError("Invalid build/attempt/commit")
    if not signed:
        raise ValueError("Only verified signed APKs may be published")
    now = now or dt.datetime.now(UTC)
    manifest_key, prefix = storage_paths(app)
    size = apk.stat().st_size
    if size < 1 or size > MAX_APK_BYTES:
        raise ValueError("APK size outside supported R2 REST API range")
    data = apk.read_bytes()
    if len(data) != size or not data.startswith(b"PK"):
        raise ValueError("Invalid APK file (expected ZIP)")
    old = read_manifest(store, app)
    if old and max(e["buildNumber"] for e in old) > build:
        raise RuntimeError("Newer build already published; refusing stale release")
    name = f"{app}-{version}-build{build}-a{attempt}-{commit[:7]}.apk"
    if not filenames(app, name):
        raise ValueError("Invalid generated APK name")
    digest = hashlib.sha256(data).hexdigest()
    for entry in old:
        if entry["fileName"] == name and entry.get("sha256") != digest:
            raise RuntimeError("Existing filename has different content; increment run attempt")
        if entry["buildNumber"] == build and entry["fileName"] != name:
            previous = re.search(r"-a([1-9][0-9]*)-[a-f0-9]{7,64}\.apk$", entry["fileName"])
            if previous and int(previous.group(1)) > attempt:
                raise RuntimeError("Newer attempt already published")
    entry = {"fileName": name, "url": download_url(app, name), "versionName": version, "buildNumber": build,
             "commit": commit, "sizeBytes": size, "builtAt": now.isoformat().replace("+00:00", "Z"),
             "sha256": digest, "signed": True}
    # Single publisher workflow per app, with a non-canceling concurrency group.
    store.put(prefix + name, data, APK_TYPE)
    if read_manifest(store, app) != old:
        raise RuntimeError("Manifest changed during upload; retry with serialized publisher")
    entries = [entry] + sorted((r for r in old if r["fileName"] != name),
                              key=lambda r: (r["buildNumber"], r["builtAt"]), reverse=True)
    entries = entries[:KEEP]
    store.put(manifest_key, json.dumps({"releases": entries}, ensure_ascii=False, indent=2).encode(), "application/json")
    if read_manifest(store, app) != entries:
        raise RuntimeError("Manifest verification failed; no cleanup performed")
    print(f"Published {app}: {name} ({size} bytes), retained manifest entries: {len(entries)}")
    # List the entire prefix before deleting any object. If listing is unsupported, publish has
    # succeeded but cleanup is skipped/fails closed. Future successful builds retry cleanup.
    try:
        candidates = cleanup_candidates(app, entries, list(store.list(prefix)), now)
    except Exception:
        if apply_prune:
            raise
        print("Cleanup preview unavailable; no objects deleted")
        return entries
    print(f"Cleanup {'enabled' if apply_prune else 'dry-run'}: {len(candidates)} candidate(s)")
    for key in candidates:
        print(f"  {'delete' if apply_prune else 'would delete'} {key}")
        if apply_prune:
            if read_manifest(store, app) != entries:
                raise RuntimeError("Manifest changed during cleanup; stopping")
            store.delete(key)
    return entries


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--app", required=True)
    parser.add_argument("--apk", type=Path, required=True)
    parser.add_argument("--version", required=True)
    parser.add_argument("--build", type=int, required=True)
    parser.add_argument("--commit", required=True)
    parser.add_argument("--attempt", type=int, default=1)
    parser.add_argument("--signed", action="store_true", help="Caller has verified APK signature")
    parser.add_argument("--apply-prune", action="store_true", help="Opt in to deletion of old, unlisted APKs")
    args = parser.parse_args()
    store = R2(os.environ.get("CLOUDFLARE_ACCOUNT_ID"), os.environ.get("R2_BUCKET", "ai-twitter-apk"),
               os.environ.get("CLOUDFLARE_API_TOKEN"))
    publish(store, args.app, args.apk, args.version, args.build, args.commit, args.attempt,
            args.signed, args.apply_prune)


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        print(f"Publish failed ({type(error).__name__}): {error}", file=sys.stderr)
        sys.exit(1)
