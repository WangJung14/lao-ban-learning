import unittest

from laoban_pipeline.characters import extract_characters
from laoban_pipeline.dataset import Vocabulary


class CharacterTests(unittest.TestCase):
    def test_repeated_and_supplementary_characters(self):
        records = (
            Vocabulary("1", 1, "妈妈", "māma", "Mẹ"),
            Vocabulary("2", 2, "A𠀀", "a", "Demo"),
        )
        chars = {item["hanzi"]: item for item in extract_characters(records)}
        self.assertEqual([0, 1], [x["position"] for x in chars["妈"]["occurrences"]])
        self.assertEqual(1, chars["𠀀"]["occurrences"][0]["position"])
        self.assertNotIn("A", chars)
