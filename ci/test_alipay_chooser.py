"""Regression checks for the clone Taobao -> Alipay chooser chain."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / 'src' / 'main' / 'java' / 'io' / 'github' / 'isxlan0' / 'miappxspace'


def source(name):
    return (JAVA / name).read_text(encoding='utf-8')


class AlipayChooserTests(unittest.TestCase):
    def test_alipay_is_not_direct_allowed(self):
        text = source('ProfileRouting.java')
        self.assertNotIn('"com.eg.android.AlipayGphone".equals(pkg)', text)
        self.assertIn('showResolver(m,intent,pkg,calling,caller,ids)', text)

    def test_alipay_relation_is_pending_for_callback_pin(self):
        text = source('ProfileRouting.java')
        self.assertIn('LEGACY_SSO_AIMS', text)
        self.assertIn('"com.tencent.mm"', text)
        self.assertIn('"com.eg.android.AlipayGphone"', text)
        self.assertIn('if(!MiAppOptions.generalResolverMode())return;', text)
        self.assertIn('if(!LEGACY_SSO_AIMS.contains(aim))return;', text)
        self.assertIn('noteCloneResolver(pkg,calling,caller)', text)

    def test_hook_pins_sso_relation_for_both_apps(self):
        text = source('ProfileHook.java')
        self.assertIn('ProfileRouting.consumeCloneResolver', text)
        self.assertIn('Resolver cached relation pinned to source user', text)
        self.assertNotIn('WeChat SSO cached relation pinned', text)


if __name__ == '__main__':
    unittest.main()
