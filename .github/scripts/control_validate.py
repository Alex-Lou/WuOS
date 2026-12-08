#!/usr/bin/env python3
"""The emergency control file's check (docs/controle-urgence.md), as CI runs it
before publishing control/control.json. The same rules as the phones'
(app/src/main/java/app/wuos/control/Control.kt), on purpose in plain words:

  - the document has the v1 shape (owners, devices, sig), with only integers,
    strings, booleans, arrays and objects;
  - each signature is ECDSA P-256 / SHA-256 (DER, base64) over the canonical
    JSON of the document without "sig" (sorted keys, no spaces, UTF-8);
  - with a current file: seq goes up, at least 1 valid signature of a current
    owner, and 2 of distinct current owners when the owners change;
  - without one (404 on the server, the very first file): 2 valid signatures
    of distinct owners it declares, one of them the « paper » one.

As a command:  control_validate.py NEW.json [CURRENT.json]
(no CURRENT: the first file). Prints the new seq; exits 1 with the reason.
Needs the « cryptography » library.
"""
import base64
import hashlib
import hmac
import json
import sys

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

ROLES = ("phone", "pc", "paper")
STATES = ("ok", "restricted", "quarantined")
# The order of P-256 (the paper key is reduced modulo it).
N = 0xFFFFFFFF00000000FFFFFFFFFFFFFFFFBCE6FAADA7179E84F3B9CAC2FC632551
BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"


class Refused(Exception):
    """The document is not accepted; the message says why."""


# ---------------------------------------------------------------- reading


def _no_float(text):
    raise Refused(f"number « {text} » is not an integer")


def _no_constant(text):
    raise Refused(f"« {text} » is not allowed")


def _pairs(pairs):
    seen = {}
    for key, value in pairs:
        if key in seen:
            raise Refused(f"key « {key} » given twice")
        seen[key] = value
    return seen


def _only_plain(value, where="document"):
    if value is None:
        raise Refused(f"null is not allowed ({where})")
    if isinstance(value, float):
        raise Refused(f"a decimal number is not allowed ({where})")
    if isinstance(value, dict):
        for k, v in value.items():
            _only_plain(v, k)
    elif isinstance(value, list):
        for v in value:
            _only_plain(v, where)
    elif isinstance(value, str):
        try:
            value.encode("utf-8")
        except UnicodeEncodeError:
            raise Refused(f"a broken character in a text ({where})")


def parse(text):
    """The document from its JSON text; Refused when it is not plain JSON of the allowed kinds."""
    try:
        doc = json.loads(text, parse_float=_no_float, parse_constant=_no_constant, object_pairs_hook=_pairs)
    except Refused:
        raise
    except (ValueError, TypeError) as e:
        raise Refused(f"not JSON: {e}")
    _only_plain(doc)
    if not isinstance(doc, dict):
        raise Refused("the document is not an object")
    return doc


def canonical(value):
    """Sorted keys, no spaces, UTF-8 (as the phones and the PC write it)."""
    return json.dumps(value, sort_keys=True, separators=(",", ":"), ensure_ascii=False).encode("utf-8")


def signed_bytes(doc):
    """What the signatures cover: the document without « sig »."""
    return canonical({k: v for k, v in doc.items() if k != "sig"})


# ---------------------------------------------------------------- shape


def _is_int(v):
    return isinstance(v, int) and not isinstance(v, bool)


def public_key(b64):
    """An owner's key (SPKI DER, base64) as a P-256 key; Refused otherwise."""
    try:
        der = base64.b64decode(b64, validate=True)
        key = serialization.load_der_public_key(der)
    except Exception:
        raise Refused("an owner's key is not readable")
    if not isinstance(key, ec.EllipticCurvePublicKey) or key.curve.name != "secp256r1":
        raise Refused("an owner's key is not ECDSA P-256")
    return key


def check_shape(doc):
    if not _is_int(doc.get("v")) or doc["v"] != 1:
        raise Refused("v is not 1")
    if not _is_int(doc.get("seq")) or doc["seq"] < 1:
        raise Refused("seq is not a positive integer")
    if not isinstance(doc.get("issued"), str):
        raise Refused("issued is missing")
    owners = doc.get("owners")
    if not isinstance(owners, list) or not owners:
        raise Refused("owners is missing")
    ids, pubs = set(), set()
    for o in owners:
        if not isinstance(o, dict) or not isinstance(o.get("id"), str) or not o["id"]:
            raise Refused("an owner has no id")
        if o.get("role") not in ROLES:
            raise Refused(f"owner {o['id']}: unknown role")
        if not isinstance(o.get("pub"), str):
            raise Refused(f"owner {o['id']}: no key")
        public_key(o["pub"])
        if o["id"] in ids or o["pub"] in pubs:
            raise Refused(f"owner {o['id']} given twice")
        ids.add(o["id"])
        pubs.add(o["pub"])
    devices = doc.get("devices")
    if not isinstance(devices, dict):
        raise Refused("devices is missing")
    for name, d in devices.items():
        if not isinstance(d, dict):
            raise Refused(f"device {name} is not an object")
        if d.get("state") not in STATES:
            raise Refused(f"device {name}: unknown state")
        for key in ("updates", "installs", "tower"):
            if key in d and not isinstance(d[key], bool):
                raise Refused(f"device {name}: {key} is not true or false")
        for key in ("name", "app", "wulink_fpr"):
            if key in d and not isinstance(d[key], str):
                raise Refused(f"device {name}: {key} is not a text")
    sigs = doc.get("sig")
    if not isinstance(sigs, list):
        raise Refused("sig is missing")
    for s in sigs:
        if not isinstance(s, dict) or not isinstance(s.get("by"), str) or not isinstance(s.get("sig"), str):
            raise Refused("a signature is not {by, sig}")


# ---------------------------------------------------------------- the rules


def valid_signers(doc, owners):
    """The ids of [owners] whose signature of [doc] is valid (each counted once)."""
    by_id = {o["id"]: o for o in owners}
    data = signed_bytes(doc)
    good = set()
    for s in doc["sig"]:
        owner = by_id.get(s["by"])
        if owner is None:
            continue
        try:
            sig = base64.b64decode(s["sig"], validate=True)
            public_key(owner["pub"]).verify(sig, data, ec.ECDSA(hashes.SHA256()))
            good.add(owner["id"])
        except (InvalidSignature, ValueError, Refused):
            continue
    return good


def owner_set(owners):
    """The owners as a set: their order is no change."""
    return {(o["id"], o["role"], o["pub"]) for o in owners}


def accept(new, current=None):
    """Raises Refused unless [new] may follow [current] (None: the very first file)."""
    check_shape(new)
    if current is None:
        good = valid_signers(new, new["owners"])
        roles = {o["id"]: o["role"] for o in new["owners"]}
        if len(good) < 2:
            raise Refused("the first file needs 2 valid signatures of distinct owners")
        if not any(roles[i] == "paper" for i in good):
            raise Refused("the first file needs the paper key's signature")
        return
    check_shape(current)
    if new["seq"] <= current["seq"]:
        raise Refused(f"seq {new['seq']} is not above {current['seq']}")
    good = valid_signers(new, current["owners"])
    if not good:
        raise Refused("no valid signature of a current owner")
    if owner_set(new["owners"]) != owner_set(current["owners"]) and len(good) < 2:
        raise Refused("the owners change: 2 signatures of distinct current owners are needed")


# ---------------------------------------------------------------- the paper key (for the tests' vectors)


def paper_bytes(code):
    """The 32 bytes of a paper code (base32, any case, spaces and dashes ignored; 0/1/8 read as O/I/B)."""
    text = code.upper().replace(" ", "").replace("-", "").replace("0", "O").replace("1", "I").replace("8", "B")
    if len(text) != 52 or any(c not in BASE32 for c in text):
        raise Refused("not a paper code")
    bits = 0
    for c in text:
        bits = (bits << 5) | BASE32.index(c)
    if bits & 0xF:
        raise Refused("not a paper code")
    return (bits >> 4).to_bytes(32, "big")


def paper_code(raw):
    """32 bytes as the paper shows them: base32 in groups of 4."""
    bits = int.from_bytes(raw, "big") << 4
    text = "".join(BASE32[(bits >> (5 * (51 - i))) & 31] for i in range(52))
    return " ".join(text[i:i + 4] for i in range(0, 52, 4))


def paper_private(raw):
    prk = hmac.new(b"wu-owner-paper", raw, hashlib.sha256).digest()
    okm = hmac.new(prk, b"p256" + b"\x01", hashlib.sha256).digest()
    d = int.from_bytes(okm, "big") % N
    return ec.derive_private_key(d or 1, ec.SECP256R1())


def public_b64(key):
    der = key.public_key().public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)
    return base64.b64encode(der).decode()


# ---------------------------------------------------------------- the command


def main(argv):
    if len(argv) not in (2, 3):
        print("usage: control_validate.py NEW.json [CURRENT.json]", file=sys.stderr)
        return 2
    try:
        with open(argv[1], encoding="utf-8") as f:
            new = parse(f.read())
        current = None
        if len(argv) == 3:
            with open(argv[2], encoding="utf-8") as f:
                current = parse(f.read())
        accept(new, current)
    except Refused as e:
        print(f"refused: {e}", file=sys.stderr)
        return 1
    print(new["seq"])
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
