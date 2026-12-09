"""Independent CF03 shape + host Ed25519/P256 verification of ephemeral public vectors."""

import base64
import hashlib
import json
import sys
from pathlib import Path
from cryptography.hazmat.primitives.asymmetric import ec, ed25519
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.exceptions import InvalidSignature
from jsonschema import Draft202012Validator


def b64(s):
    raw = base64.urlsafe_b64decode(s + "=" * ((-len(s)) % 4))
    assert base64.urlsafe_b64encode(raw).decode().rstrip("=") == s
    return raw


def canonical(x):
    return json.dumps(
        x, ensure_ascii=False, separators=(",", ":"), sort_keys=True
    ).encode("utf-8")


def message(p, body):
    return ("LAOBAN-CF05-RESEARCH/v1/" + p + "\0").encode("ascii") + body


def rejected(fn):
    try:
        fn()
    except InvalidSignature:
        return
    raise AssertionError("invalid signature accepted")


data = json.loads(Path(sys.argv[1]).read_text())
schema = json.loads(
    (
        Path(__file__).resolve().parent / "../../09S.02/cf03/core-candidate.schema.json"
    ).read_text()
)
Draft202012Validator.check_schema(schema)


def shape(kind, v):
    Draft202012Validator(
        {"$defs": schema["$defs"], "$ref": "#/$defs/" + kind}
    ).validate(v)


for name, purpose, kind in [
    ("descriptor", "LEARNING_DISTRIBUTION", "Descriptor"),
    ("grant", "OFFLINE_LEARNING", "Grant"),
]:
    e = data[name]
    shape("SignedEnvelope", e)
    body = b64(e["payloadBase64url"])
    p = json.loads(body)
    shape(kind, p)
    assert canonical(p) == body
    k = serialization.load_der_public_key(b64(data[name + "Key"]))
    assert isinstance(k, ed25519.Ed25519PublicKey)
    sig = b64(e["signatureBase64url"])
    k.verify(sig, message(purpose, body))
    rejected(lambda: k.verify(sig, message(purpose, body + b" ")))
    rejected(lambda: k.verify(sig, message("DEVICE_PROOF", body)))
    rejected(lambda: k.verify(sig[:-1] + bytes([sig[-1] ^ 1]), message(purpose, body)))
key = serialization.load_der_public_key(b64(data["deviceKey"]))
assert isinstance(key, ec.EllipticCurvePublicKey) and isinstance(
    key.curve, ec.SECP256R1
)
assert hashlib.sha256(b64(data["deviceKey"])).hexdigest() == data["deviceThumbprint"]
c = canonical(data["challenge"])
s = b64(data["proof"])
key.verify(s, message("DEVICE_PROOF", c), ec.ECDSA(hashes.SHA256()))
rejected(
    lambda: key.verify(s, message("DEVICE_PROOF", c + b" "), ec.ECDSA(hashes.SHA256()))
)
# Emit only public vector bytes for Java; no private material.
out = Path(sys.argv[2])
out.mkdir()
for name, purpose in [
    ("descriptor", "LEARNING_DISTRIBUTION"),
    ("grant", "OFFLINE_LEARNING"),
]:
    e = data[name]
    (out / (name + ".der")).write_bytes(b64(data[name + "Key"]))
    (out / (name + ".sig")).write_bytes(b64(e["signatureBase64url"]))
    (out / (name + ".msg")).write_bytes(message(purpose, b64(e["payloadBase64url"])))
(out / "device.der").write_bytes(b64(data["deviceKey"]))
(out / "device.sig").write_bytes(s)
(out / "device.msg").write_bytes(message("DEVICE_PROOF", c))
print(
    json.dumps(
        {
            "status": "PASS",
            "signatures": 3,
            "negative": 7,
            "schemaShapes": 4,
            "scope": "host public vector interop",
        }
    )
)
