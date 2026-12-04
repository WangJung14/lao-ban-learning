import unittest

from laoban_pipeline.character_verification import (
    batch_character_lookup,
    expected_links,
    task06_baseline,
    verify_audio,
)
from laoban_pipeline.dataset import PipelineError

WORD = "00000000-0000-4000-8000-000000000001"
LEVEL = "00000000-0000-4000-8000-000000000002"
DRAFT = "00000000-0000-4000-8000-000000000003"
ASSET = "00000000-0000-4000-8000-000000000004"
RUN = "00000000-0000-4000-8000-000000000005"
DIGEST = "a" * 64
ITEM = {
    "sourceId": "001",
    "wordId": WORD,
    "hanzi": "一",
    "pinyin": "yī",
    "originalRevisionNo": 1,
    "observedRevisionNo": 3,
}
ROW = {
    "sourceId": "001",
    "wordId": WORD,
    "hanzi": "一",
    "pinyin": "yī",
    "revisionNo": 2,
    "assetId": ASSET,
    "sourceType": "NATIVE",
    "defaultType": "NATIVE",
    "status": "VERIFIED",
    "linked": True,
    "defaultVerified": True,
    "reviewStatus": "APPROVED",
    "rightsStatus": "PENDING",
}
REPORT = {
    "schemaVersion": "hybrid-verification-1",
    "runId": RUN,
    "levelId": LEVEL,
    "draftId": DRAFT,
    "fullAcceptance": True,
    "scopePassed": True,
    "backendCoverageMatchesMappedScope": True,
    "totalMapped": 1,
    "authorized": 1,
    "verifiedAuthorized": 1,
    "items": [ROW],
}
RECONCILED = {"levelId": LEVEL, "draftId": DRAFT, "items": [ITEM]}
LINK = {"assetId": ASSET, "reading": "yī", "locale": "cmn", "isDefault": True}
CURRENT = {"revision": 3, "audio": [LINK], "images": []}


class ReadOnlyClient:
    def __init__(self):
        self.digest = DIGEST
        self.restricted = False
        self.reads = []
        self.asset_reads = 0

    def request(self, method, path, *, expected, params):
        self.reads.append(method)
        assert method == "GET"
        assert params == {"draftId": DRAFT, "revisionNo": 2}
        return {"id": WORD, "revisionNo": 2, "audio": [LINK], "images": []}

    def asset(self, ident):
        self.asset_reads += 1
        return {
            "id": ident,
            "format": "MP3",
            "mediaType": "AUDIO",
            "status": "READY",
            "reviewStatus": "APPROVED",
            "rightsStatus": "RESTRICTED" if self.restricted else "PENDING",
            "sha256": DIGEST,
            "sizeBytes": 100,
            "sourceType": "NATIVE",
            "rowVersion": 2,
        }

    def preview_audio_hash(self, ident, size):
        assert ident == ASSET and size == 100
        return self.digest


class CharacterCoverageTests(unittest.TestCase):
    def test_task06_report_must_match_entire_draft_and_identity(self):
        self.assertEqual(task06_baseline(REPORT, RECONCILED), {"001": ROW})
        for invalid in (
            {**REPORT, "fullAcceptance": False},
            {**REPORT, "draftId": LEVEL},
            {**REPORT, "items": [{**ROW, "sourceId": "1"}]},
            {**REPORT, "items": [{**ROW, "revisionNo": 4}]},
        ):
            with self.assertRaises(PipelineError):
                task06_baseline(invalid, RECONCILED)

    def test_audio_verified_against_historical_revision(self):
        client = ReadOnlyClient()
        result = verify_audio(client, ITEM, DRAFT, CURRENT, ROW)
        self.assertEqual(result["defaultType"], "NATIVE")
        self.assertEqual(result["audioAssets"][0]["sha256"], DIGEST)
        self.assertEqual(client.reads, ["GET"])
        self.assertEqual(client.asset_reads, 2)

    def test_default_flag_change_and_missing_audio_fail(self):
        client = ReadOnlyClient()
        for current in (
            {**CURRENT, "audio": [{**LINK, "isDefault": False}]},
            {**CURRENT, "audio": []},
            {**CURRENT, "images": [{"assetId": ASSET}]},
        ):
            with self.assertRaises(PipelineError):
                verify_audio(client, ITEM, DRAFT, current, ROW)

    def test_corrupt_or_restricted_audio_fails(self):
        client = ReadOnlyClient()
        client.digest = "b" * 64
        with self.assertRaises(PipelineError):
            verify_audio(client, ITEM, DRAFT, CURRENT, ROW)
        client.digest = DIGEST
        client.restricted = True
        with self.assertRaises(PipelineError):
            verify_audio(client, ITEM, DRAFT, CURRENT, ROW)

    def test_batch_lookup_is_bounded_and_fresh(self):
        class BatchClient:
            def __init__(self):
                self.calls = []
                self.version = 1

            def lookup(self, chars):
                self.calls.append(list(chars))
                return {char: {"revisionNo": self.version} for char in chars}

        client = BatchClient()
        chars = [chr(0x4E00 + i) for i in range(300)]
        first = batch_character_lookup(client, chars)
        self.assertEqual([len(call) for call in client.calls], [100, 100, 100])
        client.version = 2
        second = batch_character_lookup(client, chars)
        self.assertEqual(len(client.calls), 6)
        self.assertNotEqual(first, second)

    def test_expected_links_keep_repeated_positions_and_readings(self):
        result = expected_links(
            [
                {"hanzi": "妈", "position": 0, "reading": "mā"},
                {"hanzi": "妈", "position": 1, "reading": "ma"},
            ],
            {"妈": {"id": ASSET, "revisionNo": 2}},
        )
        self.assertEqual([row["position"] for row in result], [0, 1])
        self.assertEqual([row["reading"] for row in result], ["mā", "ma"])
        self.assertEqual({row["characterRevisionNo"] for row in result}, {2})
