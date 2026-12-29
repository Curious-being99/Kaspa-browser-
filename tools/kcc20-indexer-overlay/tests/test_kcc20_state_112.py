from __future__ import annotations

import json
import unittest
from pathlib import Path

from covenant_indexer.kcc20 import decode_state


FIXTURE = Path(__file__).parent / "fixtures" / "kcc20_state_112.json"


class Kcc20CanonicalStateTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.fixture = json.loads(FIXTURE.read_text())

    def test_decodes_canonical_112_byte_fixture(self):
        encoded = bytes.fromhex(self.fixture["encoded_hex"])
        decoded = decode_state(encoded)
        expected = self.fixture["expected"]
        self.assertEqual(len(encoded), 112)
        self.assertEqual(str(decoded.amount), expected["amount"])
        self.assertEqual(decoded.owner.hex(), expected["owner"])
        self.assertEqual(decoded.owner_scheme, expected["owner_scheme"])
        self.assertEqual(decoded.borrow_guard.hex(), expected["borrow_guard"])
        self.assertEqual(decoded.borrow_scheme, expected["borrow_scheme"])
        self.assertEqual(
            decoded.extension_commitment.hex(), expected["extension_commitment"]
        )

    def test_rejects_wrong_total_lengths(self):
        encoded = bytes.fromhex(self.fixture["encoded_hex"])
        for candidate in (encoded[:-1], encoded + b"\x00"):
            with self.subTest(length=len(candidate)):
                with self.assertRaises(ValueError):
                    decode_state(candidate)

    def test_rejects_noncanonical_push_lengths(self):
        encoded = bytearray.fromhex(self.fixture["encoded_hex"])
        encoded[0] = 7
        with self.assertRaises(ValueError):
            decode_state(bytes(encoded))

    def test_rejects_unsupported_owner_scheme(self):
        encoded = bytearray.fromhex(self.fixture["encoded_hex"])
        encoded[42] = 5
        with self.assertRaises(ValueError):
            decode_state(bytes(encoded))

    def test_rejects_unsupported_borrow_scheme(self):
        encoded = bytearray.fromhex(self.fixture["encoded_hex"])
        encoded[76] = 4
        with self.assertRaises(ValueError):
            decode_state(bytes(encoded))


if __name__ == "__main__":
    unittest.main()
