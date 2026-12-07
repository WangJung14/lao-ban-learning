import json
import tempfile
import unittest
from pathlib import Path
from source_audit import source,digest
from evidence import compare_package
import sys
sys.path.insert(0,str(Path(__file__).resolve().parents[4]/"scripts/offline"))
from test_verify_package import archive

class SourceTests(unittest.TestCase):
    def test_shape_and_rejections(self):
        x=[{"id":1,"hanzi":"好好","pinyin":"hǎohǎo","meaning_vi":"Tốt","meaning_en":"Good"}]
        expected={"words":1,"characters":1,"links":2}
        with tempfile.TemporaryDirectory() as d:
            p=Path(d)/"source.json"
            def run(rows,sha=None):
                b=json.dumps(rows,ensure_ascii=False).encode();p.write_bytes(b);return source(p,sha or digest(b),expected)
            _,r=run(x);self.assertEqual(r["nfcDifferences"]["meaning_vi"],1)
            for rows in ([{**x[0],"id":2}],[{**x[0],"hanzi":"A好"}],[{**x[0],"meaning_vi":""}],[{**x[0],"extra":1}],[]):
                with self.assertRaises(ValueError):run(rows)
            with self.assertRaisesRegex(ValueError,"SOURCE_SHA"):run(x,"0"*64)
            b=b'[{"id":1,"id":1}]';p.write_bytes(b)
            with self.assertRaisesRegex(ValueError,"DUPLICATE_JSON_KEY"):source(p,digest(b),expected)
    def test_archive_negative_pins(self):
        rows=[{"id":1,"hanzi":"好好","pinyin":"hǎohǎo","meaning_vi":"Tốt","meaning_en":"Good"}]
        with tempfile.TemporaryDirectory() as d:
            p=Path(d)/"fixture.zip";sha=archive(p)
            with self.assertRaisesRegex(ValueError,"PACKAGE_RELEASE_PIN"):compare_package(rows,p,sha,"00000000-0000-4000-8000-000000000001","a"*64)
            with self.assertRaisesRegex(ValueError,"archive checksum mismatch"):compare_package(rows,p,"0"*64,"00000000-0000-4000-8000-000000000001","a"*64)
if __name__=="__main__":unittest.main()
