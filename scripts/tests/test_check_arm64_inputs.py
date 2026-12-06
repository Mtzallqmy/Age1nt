import struct
import unittest
from scripts.check_arm64_inputs import alignments


def synthetic_header(machine=183, boundary=16384, offset=0):
    content = bytearray(120)
    content[:7] = b"\x7fELF\x02\x01\x01"
    struct.pack_into("<HH", content, 16, 3, machine)
    struct.pack_into("<Q", content, 32, 64)
    struct.pack_into("<HH", content, 54, 56, 1)
    struct.pack_into("<IIQQQQQQ", content, 64, 1, 4, offset, 0, 0, 1, 1, boundary)
    return bytes(content)


class Arm64HeaderTests(unittest.TestCase):
    def test_aarch64_with_expected_and_legacy_alignment(self):
        self.assertEqual([16384], alignments(synthetic_header()))
        self.assertEqual([4096], alignments(synthetic_header(boundary=4096)))

    def test_truncated_wrong_architecture_and_invalid_alignment(self):
        for value in (b"\x7fELF", synthetic_header(machine=62), synthetic_header(offset=1),
                      synthetic_header(boundary=3), synthetic_header()[:-1]):
            with self.assertRaises(ValueError):
                alignments(value)
