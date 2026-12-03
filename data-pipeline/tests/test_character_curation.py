import unittest
from types import SimpleNamespace

from laoban_pipeline.character_curation import align, curate, prefill_context
from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.media.hybrid.checkpoint import fingerprint


class CharacterCurationTests(unittest.TestCase):
    def test_exact_and_tone_sensitive(self):
        self.assertEqual(align("好", "hǎo", {"好": {"hǎo"}}), (("hǎo",), "EXACT"))
        self.assertEqual(align("好", "hào", {"好": {"hǎo"}}), (None, "UNRESOLVED"))

    def test_neutral_and_added_reading(self):
        self.assertEqual(
            align("妈妈", "māma", {"妈": {"mā", "ma"}}, {"妈": {"mā"}}),
            (("mā", "ma"), "NEUTRAL_TONE"),
        )
        self.assertEqual(
            align("教", "jiāo", {"教": {"jiāo", "jiào"}}, {"教": {"jiào"}}),
            (("jiāo",), "ADDED_READING"),
        )

    def test_erhua_is_context_only(self):
        self.assertEqual(
            align("哪儿", "nǎr", {"哪": {"nǎ"}, "儿": {"ér"}}),
            (("nǎ", "r"), "ERHUA"),
        )
        self.assertEqual(align("儿", "r", {"儿": {"ér", "r"}}), (None, "UNRESOLVED"))

    def test_ambiguous_alignment_not_guessed(self):
        self.assertEqual(
            align("甲乙", "xian", {"甲": {"xi", "xia"}, "乙": {"an", "n"}}),
            (None, "AMBIGUOUS"),
        )

    def fixture(self):
        record = SimpleNamespace(
            source_id="1", source_row=1, hanzi="书", pinyin="shū", meaning_vi="Sách"
        )
        candidate = {
            "readings": [{"pinyin": "shū", "meaningViCandidates": []}],
            "traditionalVariants": ["書"],
            "strokeCounts": [4],
            "radical": "丨",
        }
        report = {
            "preparedChecksum": "a" * 64,
            "characters": [
                {
                    "hanzi": "书",
                    "occurrences": [
                        {
                            "sourceId": "1",
                            "sourceRow": 1,
                            "position": 0,
                            "word": "书",
                            "wordPinyin": "shū",
                        }
                    ],
                    "metadataCandidates": candidate,
                    "conflicts": [],
                    "sourceEvidence": {
                        "stroke": {"status": "CANDIDATE", "strokeCount": 4}
                    },
                }
            ],
        }
        template = {
            "schemaVersion": "character-metadata-review-1",
            "enrichmentFingerprint": fingerprint(report),
            "items": [{"hanzi": "书", "approved": False, "candidates": candidate}],
        }
        glossary = {
            "schemaVersion": "character-curation-glossary-1",
            "enrichmentFingerprint": fingerprint(report),
            "items": {},
        }
        return [record], report, template, glossary

    def test_direct_gloss_and_no_auto_approval(self):
        draft, context, summary = curate(*self.fixture())
        self.assertEqual(draft["items"][0]["metadata"]["meaningVi"], "Sách")
        self.assertEqual(
            draft["items"][0]["metadata"]["readings"][0]["meaningVi"], "Sách"
        )
        self.assertFalse(draft["items"][0]["approved"])
        self.assertFalse(context["items"][0]["approved"])
        self.assertEqual(summary["proposedPositions"], 1)

    def test_glossary_fingerprint_and_occurrence_mismatch(self):
        records, report, template, glossary = self.fixture()
        glossary["enrichmentFingerprint"] = "wrong"
        with self.assertRaises(PipelineError):
            curate(records, report, template, glossary)
        report["characters"][0]["occurrences"][0]["position"] = 1
        template["enrichmentFingerprint"] = glossary["enrichmentFingerprint"] = (
            fingerprint(report)
        )
        with self.assertRaisesRegex(PipelineError, "Occurrence mismatch"):
            curate(records, report, template, glossary)

    def test_prefill_respects_approved_plan_candidates(self):
        _, candidates, _ = curate(*self.fixture())
        template = {
            "schemaVersion": "character-context-review-1",
            "planFingerprint": "plan",
            "items": [
                {
                    "sourceId": "1",
                    "hanzi": "书",
                    "pinyin": "shū",
                    "approved": False,
                    "readings": [
                        {
                            "position": 0,
                            "hanzi": "书",
                            "reading": "",
                            "evidence": "",
                            "candidates": ["shū"],
                        }
                    ],
                }
            ],
        }
        result = prefill_context(template, candidates, "a" * 64)
        self.assertEqual(result["planFingerprint"], "plan")
        self.assertEqual(result["items"][0]["readings"][0]["reading"], "shū")
        self.assertFalse(result["items"][0]["approved"])
        self.assertEqual(template["items"][0]["readings"][0]["reading"], "")
        candidates["items"][0]["readings"][0]["reading"] = "shǔ"
        result = prefill_context(template, candidates, "a" * 64)
        self.assertEqual(result["items"][0]["readings"][0]["reading"], "")
        with self.assertRaises(PipelineError):
            prefill_context(template, candidates, "b" * 64)
