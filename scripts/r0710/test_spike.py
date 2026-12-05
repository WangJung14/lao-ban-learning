import unittest
from spike import CHANNELS, DIGEST, escape, mapping, query_body


class SpikeQueryTest(unittest.TestCase):
    def case(self, value):
        return {
            "type": "WORD",
            "topic": "t1",
            "keys": [value, value, value, value, value],
        }

    def test_scope_and_max_rank(self):
        body = query_body(self.case("a"), 0, 20)
        self.assertTrue(body["track_total_hits"])
        query = body["query"]["bool"]
        self.assertIn({"term": {"digest": DIGEST}}, query["filter"])
        self.assertIn({"term": {"release": "a"}}, query["filter"])
        self.assertIn({"term": {"type": "WORD"}}, query["filter"])
        self.assertIn({"term": {"topic": "t1"}}, query["filter"])
        dismax = query["must"][0]["dis_max"]
        self.assertEqual(0, dismax["tie_breaker"])
        self.assertEqual(14, len(dismax["queries"]))
        self.assertEqual(2001, dismax["queries"][0]["constant_score"]["boost"])
        self.assertEqual(
            [{"_score": "desc"}, {"type": "desc"}, {"entity": "asc"}], body["sort"]
        )

    def test_escaped_literal(self):
        self.assertEqual(r"\*\?\\", escape("*?\\"))
        body = query_body(self.case("*?\\"), 0, 20)
        clause = body["query"]["bool"]["must"][0]["dis_max"]["queries"][1]
        self.assertEqual(
            r"\*\?\\*",
            clause["constant_score"]["filter"]["wildcard"]["HANZI_SIMPLIFIED_wc"][
                "value"
            ],
        )

    def test_no_tone_contains(self):
        body = query_body(self.case("ma"), 0, 20)
        queries = body["query"]["bool"]["must"][0]["dis_max"]["queries"]
        tone = [q for q in queries if "PINYIN_TONE" in str(q)]
        self.assertEqual(2, len(tone))

    def test_boundary(self):
        query_body(self.case("a"), 9980, 20)
        for offset, size in [(9981, 20), (10000, 1), (-1, 20), (0, 101), (0, 0)]:
            with self.assertRaises(ValueError):
                query_body(self.case("a"), offset, size)

    def test_mapping(self):
        props = mapping()["mappings"]["properties"]
        for channel in CHANNELS:
            self.assertEqual("keyword", props[channel]["type"])
            self.assertEqual("wildcard", props[channel + "_wc"]["type"])


if __name__ == "__main__":
    unittest.main()
