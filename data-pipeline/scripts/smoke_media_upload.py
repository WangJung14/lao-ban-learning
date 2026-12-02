"""Local smoke test; uploads only a generated 1x1 PNG, never real vocabulary."""

import argparse
import getpass
import hashlib
import json
import struct
import urllib.error
import urllib.request
import uuid
import zlib


def png():
    def chunk(kind, data):
        return (
            struct.pack(">I", len(data))
            + kind
            + data
            + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)
        )

    return (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", struct.pack(">IIBBBBB", 1, 1, 8, 2, 0, 0, 0))
        + chunk(b"IDAT", zlib.compress(b"\x00\x10\x80\xc0"))
        + chunk(b"IEND", b"")
    )


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", type=int, default=8080)
    args = parser.parse_args()
    if not 1 <= args.port <= 65535:
        parser.error("Invalid port")
    base = f"http://127.0.0.1:{args.port}"

    # No proxy or redirects: credentials must stay on the local backend.
    class NoRedirect(urllib.request.HTTPRedirectHandler):
        def redirect_request(self, req, fp, code, msg, headers, newurl):
            return None

    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect())

    def request(method, path, expected, body=None, token=None, key=None, raw=False):
        headers = {}
        if token:
            headers["Authorization"] = f"Bearer {token}"
        if key:
            headers["Idempotency-Key"] = key
        if body is not None:
            headers["Content-Type"] = (
                "application/octet-stream" if raw else "application/json"
            )
            if not raw:
                body = json.dumps(body).encode("utf-8")
        req = urllib.request.Request(base + path, body, headers, method=method)
        try:
            with opener.open(req, timeout=30) as response:
                status, data = response.status, response.read(65536)
        except urllib.error.HTTPError as error:
            status, data = error.code, error.read(65536)
        if status != expected:
            raise SystemExit(f"{method} {path}: expected {expected}, got {status}")
        return json.loads(data) if data else {}

    email = input("ADMIN email: ").strip()
    password = getpass.getpass("ADMIN password: ")
    token = request(
        "POST", "/api/v1/auth/login", 200, {"email": email, "password": password}
    )["accessToken"]
    del password
    route = "/api/v1/admin/media/uploads"
    data = png()
    declaration = {
        "format": "PNG",
        "sizeBytes": len(data),
        "sha256": hashlib.sha256(data).hexdigest(),
        "sourceType": "MANUAL",
        "provider": "local-smoke",
        "sourceReference": "synthetic-png",
        "licenseReference": "internal-fixture",
        "provenance": {"synthetic": True},
    }
    key = str(uuid.uuid4())
    upload = request("POST", route, 201, declaration, token, key)
    upload_id = upload["id"]
    assert upload["status"] == "INITIATED"
    path = f"{route}/{upload_id}"
    replay = request("POST", route, 200, declaration, token, key)
    assert replay["id"] == upload_id
    print("PASS initialize and idempotency")
    request("POST", path + "/complete", 409, token=token)
    request("PUT", path + "/content", 422, b"invalid", token, raw=True)
    assert request("GET", path, 200, token=token)["status"] == "INITIATED"
    print("PASS invalid content and out-of-order completion")
    staged = request("PUT", path + "/content", 200, data, token, raw=True)
    assert staged["status"] == "UPLOADED"
    print("PASS stage")
    completed = request("POST", path + "/complete", 200, token=token)
    assert completed["status"] == "COMPLETED" and completed["assetId"]
    replay = request("POST", path + "/complete", 200, token=token)
    assert completed["assetId"] == replay["assetId"]
    print("PASS complete and retry")
    print("Upload ID:", upload_id)
    print("Asset ID:", completed["assetId"])
    print("MEDIA UPLOAD SMOKE PASSED (synthetic asset; pending review and rights)")


if __name__ == "__main__":
    main()
