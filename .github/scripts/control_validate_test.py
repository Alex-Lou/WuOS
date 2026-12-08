#!/usr/bin/env python3
"""Tests of control_validate.py, on the vectors shared with the phones' tests
(control_vectors.json, also read by app/src/test/.../control/ControlTest.kt).
Run: python3 .github/scripts/control_validate_test.py"""
import base64
import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import control_validate as cv  # noqa: E402
from cryptography.hazmat.primitives import hashes  # noqa: E402
from cryptography.hazmat.primitives.asymmetric import ec  # noqa: E402
from cryptography.hazmat.primitives.kdf.hkdf import HKDF  # noqa: E402

with open(os.path.join(HERE, "control_vectors.json"), encoding="utf-8") as f:
    V = json.load(f)


def doc(name):
    return cv.parse(V["docs"][name])


def sign(d, *roles):
    """d signed by the vectors' keys of [roles] (its old signatures dropped)."""
    data = cv.signed_bytes(d)
    out = dict(d)
    out["sig"] = []
    for role in roles:
        key = cv.paper_private(cv.paper_bytes(V["keys"][role]["code"]))
        out["sig"].append({"by": V["keys"][role]["id"], "sig": base64.b64encode(key.sign(data, ec.ECDSA(hashes.SHA256()))).decode()})
    return out


def owner(role):
    k = V["keys"][role]
    return {"id": k["id"], "role": role, "pub": k["pub"]}


class PaperKey(unittest.TestCase):
    def test_vectors(self):
        for role, k in V["keys"].items():
            raw = cv.paper_bytes(k["code"])
            self.assertEqual(raw.hex(), k["raw_hex"], role)
            self.assertEqual(cv.paper_code(raw), k["code"], role)
            key = cv.paper_private(raw)
            self.assertEqual("%064x" % key.private_numbers().private_value, k["d_hex"], role)
            self.assertEqual(cv.public_b64(key), k["pub"], role)

    def test_hkdf_is_the_standard_one(self):
        raw = bytes.fromhex(V["keys"]["paper"]["raw_hex"])
        okm = HKDF(hashes.SHA256(), 32, b"wu-owner-paper", b"p256").derive(raw)
        self.assertEqual(int.from_bytes(okm, "big") % cv.N, int(V["keys"]["paper"]["d_hex"], 16))

    def test_code_typed_loosely(self):
        code = V["keys"]["paper"]["code"]
        self.assertEqual(cv.paper_bytes(code.lower().replace(" ", "-")), cv.paper_bytes(code))
        self.assertEqual(cv.paper_bytes(code.replace("O", "0")), cv.paper_bytes(code))

    def test_code_typo_refused(self):
        code = V["keys"]["paper"]["code"]
        with self.assertRaises(cv.Refused):
            cv.paper_bytes(code[:-1])
        with self.assertRaises(cv.Refused):
            cv.paper_bytes(code[:-1] + "R")  # the last 4 bits must be zero


class Canonical(unittest.TestCase):
    def test_form(self):
        value = {"b": [1, True, "é\n\"\\\u0001/"], "a": {"z": -5, "é": 0, "Z": "x"}}
        self.assertEqual(cv.canonical(value).decode(), '{"a":{"Z":"x","z":-5,"é":0},"b":[1,true,"é\\n\\"\\\\\\u0001/"]}')

    def test_signed_bytes_vector(self):
        import hashlib
        self.assertEqual(hashlib.sha256(cv.signed_bytes(doc("device"))).hexdigest(), V["device_signed_sha256"])

    def test_refused_kinds(self):
        for text in ('{"a":1.5}', '{"a":null}', '{"a":1,"a":2}', '{"a":NaN}', "[1]", "nope", '{"a":1e3}'):
            with self.assertRaises(cv.Refused, msg=text):
                cv.parse(text)


class Rules(unittest.TestCase):
    def test_chain_accepted(self):
        cv.accept(doc("first"))
        cv.accept(doc("device"), doc("first"))
        cv.accept(doc("owners"), doc("device"))

    def test_tampered_rejected(self):
        d = doc("device")
        d["devices"]["a1b2c3d4e5f60718"]["state"] = "ok"
        with self.assertRaises(cv.Refused):
            cv.accept(d, doc("first"))

    def test_replay_rejected(self):
        with self.assertRaises(cv.Refused):
            cv.accept(doc("device"), doc("device"))
        with self.assertRaises(cv.Refused):
            cv.accept(doc("first"), doc("device"))

    def test_owner_change_needs_two(self):
        d = doc("owners")
        d["sig"] = d["sig"][:1]
        with self.assertRaises(cv.Refused):
            cv.accept(d, doc("device"))
        cv.accept(sign(doc("owners"), "phone", "paper"), doc("device"))

    def test_same_owner_twice_counts_once(self):
        d = sign(doc("owners"), "phone", "phone")
        with self.assertRaises(cv.Refused):
            cv.accept(d, doc("device"))

    def test_new_owner_signature_does_not_count(self):
        # The PC is not an owner yet: its signature does not make the 2nd one.
        with self.assertRaises(cv.Refused):
            cv.accept(sign(doc("owners"), "phone", "pc"), doc("device"))

    def test_owner_order_is_no_change(self):
        d = doc("device")
        d["owners"] = list(reversed(d["owners"]))
        d["seq"] = 3
        cv.accept(sign(d, "phone"), doc("device"))

    def test_signature_of_a_stranger_rejected(self):
        d = doc("device")
        d["seq"] = 3
        with self.assertRaises(cv.Refused):
            cv.accept(sign(d, "pc"), doc("device"))

    def test_first_needs_paper(self):
        d = doc("first")
        d["owners"] = [owner("phone"), owner("pc")]
        with self.assertRaises(cv.Refused):
            cv.accept(sign(d, "phone", "pc"))
        d["owners"] = [owner("phone"), owner("pc"), owner("paper")]
        cv.accept(sign(d, "pc", "paper"))

    def test_first_needs_two(self):
        with self.assertRaises(cv.Refused):
            cv.accept(sign(doc("first"), "paper"))

    def test_bad_shape(self):
        for change in (
            lambda d: d.update(v=2),
            lambda d: d.update(v=True),
            lambda d: d.update(seq=0),
            lambda d: d.update(owners=[]),
            lambda d: d["devices"].update(x={"state": "wiped"}),
            lambda d: d["devices"].update(x={"state": "ok", "updates": "yes"}),
            lambda d: d["owners"].append(dict(owner("phone"), id="phone-other")),
            lambda d: d["owners"][0].update(role="cloud"),
            lambda d: d["owners"][0].update(pub="AAAA"),
        ):
            d = doc("device")
            change(d)
            with self.assertRaises(cv.Refused):
                cv.accept(d, doc("first"))


class Command(unittest.TestCase):
    def run_cmd(self, *docs):
        with tempfile.TemporaryDirectory() as tmp:
            paths = []
            for i, d in enumerate(docs):
                p = os.path.join(tmp, f"{i}.json")
                with open(p, "w", encoding="utf-8") as f:
                    f.write(d)
                paths.append(p)
            return subprocess.run([sys.executable, os.path.join(HERE, "control_validate.py"), *paths], capture_output=True, text=True)

    def test_ok_prints_seq(self):
        r = self.run_cmd(V["docs"]["device"], V["docs"]["first"])
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertEqual(r.stdout.strip(), "2")

    def test_first_alone(self):
        self.assertEqual(self.run_cmd(V["docs"]["first"]).returncode, 0)

    def test_refused_exit_1(self):
        r = self.run_cmd(V["docs"]["first"], V["docs"]["device"])
        self.assertEqual(r.returncode, 1)
        self.assertIn("refused", r.stderr)


if __name__ == "__main__":
    unittest.main()
