import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from laoban_pipeline.character_links import link_word
from laoban_pipeline.client import UncertainRequest
from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.media.hybrid.checkpoint import HybridCheckpoint

WORD = "00000000-0000-4000-8000-000000000001"
DRAFT = "00000000-0000-4000-8000-000000000002"
CHAR = "00000000-0000-4000-8000-000000000003"
ASSET = "00000000-0000-4000-8000-000000000004"
ITEM = {"sourceId": "001", "wordId": WORD, "hanzi": "一", "pinyin": "yī"}
LINKS = [
    {"characterId": CHAR, "characterRevisionNo": 2, "position": 0, "reading": "yī"}
]


class FakeWordClient:
    def __init__(self):
        self.revision = 4
        self.links = []
        self.audio = [
            {"assetId": ASSET, "reading": "yī", "locale": "cmn", "isDefault": True}
        ]
        self.writes = 0

    def word(self, ident, draft):
        return {
            "id": ident,
            "draftId": draft,
            "hanzi": "一",
            "pinyin": "yī",
            "revisionNo": self.revision,
            "characters": self.links,
        }

    def word_media(self, ident, draft):
        return {
            "id": ident,
            "revisionNo": self.revision,
            "audio": self.audio,
            "images": [],
        }

    def asset(self, ident):
        return {
            "id": ident,
            "status": "READY",
            "mediaType": "AUDIO",
            "reviewStatus": "APPROVED",
            "rightsStatus": "CLEARED",
        }

    def request(self, method, path, *, expected, json):
        self.writes += 1
        assert method == "PUT"
        assert json["expectedRevisionNo"] == self.revision
        assert json["characters"][0]["expectedCharacterRevisionNo"] == 2
        self.revision += 1
        self.links = LINKS
        raise UncertainRequest("Lost response")


class WordAssociationResumeTests(unittest.TestCase):
    def test_lost_response_reconciles_without_rewriting_default_audio(self):
        client = FakeWordClient()
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "links.sqlite"
            with HybridCheckpoint(path) as store:
                store.bind({"workflow": "character-word-links-1"}, {"001": ITEM})
                with self.assertRaises(UncertainRequest):
                    link_word(client, store, ITEM, LINKS, DRAFT)
            with HybridCheckpoint(path) as store:
                store.bind({"workflow": "character-word-links-1"}, {"001": ITEM})
                result = link_word(client, store, ITEM, LINKS, DRAFT)
                self.assertEqual(result["revisionNo"], 5)
                self.assertEqual(client.writes, 1)
                self.assertTrue(client.audio[0]["isDefault"])
                client.audio = []
                with self.assertRaises(PipelineError):
                    link_word(client, store, ITEM, LINKS, DRAFT)

    def test_existing_different_links_not_overwritten(self):
        client = FakeWordClient()
        client.links = [{**LINKS[0], "characterRevisionNo": 1}]
        with tempfile.TemporaryDirectory() as folder:
            with HybridCheckpoint(Path(folder) / "links.sqlite") as store:
                store.bind({"workflow": "character-word-links-1"}, {"001": ITEM})
                with self.assertRaises(PipelineError):
                    link_word(client, store, ITEM, LINKS, DRAFT)
        self.assertEqual(client.writes, 0)

    def test_ineligible_existing_media_stops_before_write(self):
        client = FakeWordClient()
        with tempfile.TemporaryDirectory() as folder:
            with HybridCheckpoint(Path(folder) / "links.sqlite") as store:
                store.bind({"workflow": "character-word-links-1"}, {"001": ITEM})
                with patch.object(client, "asset", return_value={"status": "ARCHIVED"}):
                    with self.assertRaises(PipelineError):
                        link_word(client, store, ITEM, LINKS, DRAFT)
        self.assertEqual(client.writes, 0)
