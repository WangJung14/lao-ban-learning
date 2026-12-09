import unittest
import compare


def case(needle="*?\\"):
    return {"type": "WORD", "topic": "t1", "keys": [needle] * 5, "hits": []}


class ComparisonTest(unittest.TestCase):
    def test_all_candidate_queries_keep_full_scope(self):
        for v in compare.VARIANTS[1:]:
            with self.subTest(v=v):
                b = compare.query_variant(case(), 0, 20, v)
                self.assertTrue(b["track_total_hits"])
                self.assertEqual(
                    b["sort"], [{"_score": "desc"}, {"type": "desc"}, {"entity": "asc"}]
                )
                fields = {k for f in b["query"]["bool"]["filter"] for k in f["term"]}
                self.assertEqual(
                    fields,
                    {
                        "release",
                        "digest",
                        "level",
                        "schema",
                        "rank_version",
                        "normalizer",
                        "type",
                        "topic",
                    },
                )
                self.assertNotIn("must_not", b["query"]["bool"])
                with self.assertRaises(ValueError):
                    compare.query_variant(case(), 10000, 20, v)

    def test_literal_prefix_and_contains(self):
        for v in ("native_prefix", "keyword_only"):
            clauses = compare.query_variant(case(), 0, 20, v)["query"]["bool"]["must"][
                0
            ]["dis_max"]["queries"]
            self.assertEqual(len(clauses), 14)
            prefix = clauses[1]["constant_score"]["filter"]["prefix"]
            self.assertEqual(prefix, {"HANZI_SIMPLIFIED": {"value": "*?\\"}})
            field = "HANZI_SIMPLIFIED" if v == "keyword_only" else "HANZI_SIMPLIFIED_wc"
            self.assertEqual(
                clauses[2]["constant_score"]["filter"]["wildcard"][field]["value"],
                r"*\*\?\\*",
            )
            tone = [x for x in clauses if "PINYIN_TONE" in str(x)]
            self.assertEqual(len(tone), 2)
            self.assertEqual(clauses[0]["constant_score"]["boost"], 2001)

    def test_mapping_isolation(self):
        original = compare.mapping_variant("r0711")
        lean = compare.mapping_variant("no_cjk")
        keyword = compare.mapping_variant("keyword_only")
        self.assertIn("fields", original["mappings"]["properties"]["HANZI_SIMPLIFIED"])
        self.assertNotIn("fields", lean["mappings"]["properties"]["HANZI_SIMPLIFIED"])
        self.assertIn("VI_wc", lean["mappings"]["properties"])
        self.assertNotIn("VI_wc", keyword["mappings"]["properties"])
        self.assertEqual(keyword["mappings"]["dynamic"], "strict")

    def test_metadata_diagnostic_is_explicit(self):
        full = compare.query_variant(case(), 0, 20, "r0711", "full")["query"]["bool"]
        reduced = compare.query_variant(case(), 0, 20, "r0711", "reduced")["query"][
            "bool"
        ]
        self.assertEqual(full["must_not"], reduced["must_not"])
        self.assertEqual(len(full["filter"]) - len(reduced["filter"]), 3)
        with self.assertRaises(compare.spike.SpikeError):
            compare.query_variant(case(), 0, 20, "no_cjk", "reduced")

    def test_gate_requires_both_complete_rounds(self):
        def entry(round_no, variant="no_cjk"):
            return {
                "variant": variant,
                "round": round_no,
                "mappingChecks": 10,
                "parityChecks": 47,
                "measurements": [
                    {
                        "scenario": s,
                        "candidate": True,
                        "errors": 0,
                        "successes": 100,
                        "p95Ms": 199,
                    }
                    for s in compare.SCENARIOS
                ],
            }

        report = {"runs": [entry(1), entry(2), entry(1, "r0710"), entry(2, "r0710")]}
        self.assertEqual(
            compare.evaluate(report)["eligibleScreeningVariants"], ["no_cjk"]
        )
        report["runs"][1]["measurements"][0]["p95Ms"] = 201
        self.assertEqual(compare.evaluate(report)["eligibleScreeningVariants"], [])
        report["runs"][1]["measurements"][0]["p95Ms"] = 199
        report["runs"][1]["round"] = 1
        self.assertEqual(compare.evaluate(report)["eligibleScreeningVariants"], [])


if __name__ == "__main__":
    unittest.main()
