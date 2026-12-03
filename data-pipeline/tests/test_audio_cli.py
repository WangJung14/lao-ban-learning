import unittest
from unittest.mock import patch

from laoban_pipeline.cli import main


class AudioCliTests(unittest.TestCase):
    def test_generation_requires_license_confirmation_before_loading_model(self):
        with patch("laoban_pipeline.media.audio.cli.KokoroProvider") as provider:
            result = main(
                [
                    "media",
                    "generate-audio",
                    "--text",
                    "学习",
                    "--pinyin",
                    "xué xí",
                    "--output",
                    "unused-output",
                ]
            )
        self.assertEqual(1, result)
        provider.assert_not_called()
