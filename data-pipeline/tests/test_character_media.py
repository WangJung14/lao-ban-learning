import unittest

from laoban_pipeline.character_media import CharacterMediaClient, approved
from laoban_pipeline.media.hybrid.upload import same_declaration


class CharacterMediaTests(unittest.TestCase):
    def test_stroke_format_does_not_match_audio_asset(self):
        declaration = {
            "format": "HANZI_WRITER_JSON",
            "sizeBytes": 20,
            "sha256": "a" * 64,
            "sourceType": "EXTERNAL",
            "provider": "test",
            "sourceReference": "fixture",
            "licenseReference": "fixture",
            "provenance": {"hanzi": "一"},
        }
        self.assertTrue(
            same_declaration({**declaration, "mediaType": "STROKE_DATA"}, declaration)
        )
        self.assertFalse(
            same_declaration({**declaration, "mediaType": "AUDIO"}, declaration)
        )
        self.assertEqual(CharacterMediaClient.max_media_bytes, 512 * 1024)

    def test_review_gate(self):
        row = {"status": "READY", "reviewStatus": "APPROVED", "rightsStatus": "PENDING"}
        self.assertTrue(approved(row))
        self.assertFalse(approved({**row, "reviewStatus": "PENDING_REVIEW"}))
        self.assertFalse(approved({**row, "rightsStatus": "RESTRICTED"}))
