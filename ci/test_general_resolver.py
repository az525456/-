"""Regression checks for the 1.0.64 general resolver mode and settings."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / 'src' / 'main' / 'java' / 'io' / 'github' / 'isxlan0' / 'miappxspace'


def source(name):
    return (JAVA / name).read_text(encoding='utf-8')


class GeneralResolverTests(unittest.TestCase):
    def test_options_persist_mode_exceptions_and_clear_token(self):
        text = source('MiAppOptions.java')
        self.assertIn('RESOLVER_MODE = "resolverMode"', text)
        self.assertIn('RESOLVER_EXCEPTIONS = "resolverExceptions"', text)
        self.assertIn('CLEAR_ALL_RESOLVER_DEFAULTS = "clearAllResolverDefaults"', text)
        self.assertIn('static boolean generalResolverMode()', text)
        self.assertIn('static boolean isResolverException(String pkg)', text)
        self.assertIn('static synchronized void setResolverMode(boolean general)', text)
        self.assertIn('static synchronized long requestClearAllResolverDefaults()', text)
        self.assertIn('out.putBoolean("generalResolverMode", generalResolverMode())', text)
        self.assertIn('!RESOLVER_MODE.equals(key) && !RESOLVER_EXCEPTIONS.equals(key)', text)

    def test_backend_exposes_settings_rpc(self):
        text = source('ProfileBackend.java')
        self.assertIn('"clear-all-resolver-defaults".equals(op)', text)
        self.assertIn('"set-resolver-mode".equals(op)', text)
        self.assertIn('"set-resolver-exceptions".equals(op)', text)

    def test_routing_applies_general_mode_and_exceptions(self):
        text = source('ProfileRouting.java')
        self.assertIn('static boolean chooserExempt(String pkg)', text)
        self.assertIn('chooserExempt(pkg)||directAllowed(', text)
        self.assertIn('MiAppOptions.isResolverException(aim)', text)
        self.assertIn('if(!MiAppOptions.generalResolverMode())return;', text)
        self.assertIn('if(!LEGACY_SSO_AIMS.contains(aim))return;', text)
        self.assertIn('"com.eg.android.AlipayGphone"', text)

    def test_pin_is_limited_to_sso_sdks(self):
        text = source('ProfileRouting.java')
        self.assertIn('private static final Set<String> LEGACY_SSO_AIMS', text)
        self.assertIn('"com.tencent.mm"', text)
        self.assertIn('"com.eg.android.AlipayGphone"', text)
        self.assertNotIn('"com.tencent.mobileqq"', text)
        self.assertNotIn('cn.cyberIdentity', text)

    def test_hook_logs_generic_relation_pin(self):
        text = source('ProfileHook.java')
        self.assertIn('Resolver cached relation pinned to source user', text)
        self.assertIn('(1.0.64)', text)

    def test_clear_all_wipes_every_saved_choice(self):
        text = source('LoginDefaultReset.java')
        self.assertIn('ACTION_CLEAR_ALL', text)
        self.assertIn('static void clearAll(Context context, SharedPreferences prefs)', text)
        self.assertIn('prefs.edit().clear().apply()', text)
        self.assertIn('APPLIED_ALL_TOKEN', text)

    def test_main_page_has_settings_controls(self):
        text = source('MainActivity.java')
        self.assertIn('选择器模式：通用（点击切兼容）', text)
        self.assertIn('选择器例外包名：', text)
        self.assertIn('清除全部默认选择（下次重新询问）', text)
        self.assertIn('LoginDefaultReset.ACTION_CLEAR_ALL', text)
        self.assertIn('"set-resolver-mode"', text)
        self.assertIn('"set-resolver-exceptions"', text)


if __name__ == '__main__':
    unittest.main()
