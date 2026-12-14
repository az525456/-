"""Regression checks for home-page rounded row spacing."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / 'src' / 'main' / 'java' / 'io' / 'github' / 'isxlan0' / 'miappxspace' / 'MainActivity.java'


class CardSpacingTests(unittest.TestCase):
    def test_rounded_rows_share_8dp_gap(self):
        text = MAIN.read_text(encoding='utf-8')
        self.assertIn('private LinearLayout.LayoutParams cardRowLp()', text)
        self.assertIn('params.bottomMargin = dp(8);', text)
        # boot button + space/app/action pickers
        self.assertGreaterEqual(text.count('cardRowLp()'), 4)


if __name__ == '__main__':
    unittest.main()
