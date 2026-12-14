"""Regression checks for the WeChat/QQ remembered-choice clear switch."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / 'src' / 'main' / 'java' / 'io' / 'github' / 'isxlan0' / 'miappxspace'


def source(name):
    return (JAVA / name).read_text(encoding='utf-8')


class LoginDefaultWiringTests(unittest.TestCase):
    def test_home_button_requests_clear(self):
        main = source('MainActivity.java')
        self.assertIn('清除微信/QQ默认选择（下次重新询问）', main)
        self.assertIn('ProfileRpc.call("clear-login-defaults", null, -1)', main)

    def test_rpc_token_pipeline(self):
        options = source('MiAppOptions.java')
        backend = source('ProfileBackend.java')
        self.assertIn('requestClearLoginDefaults', options)
        self.assertIn('clearLoginDefaultsToken', options)
        self.assertIn('CLEAR_LOGIN_DEFAULTS.equals(key)', options)
        self.assertIn('"clear-login-defaults".equals(op)', backend)
        self.assertIn('out.putLong("clearLoginDefaults",token)', backend)

    def test_securitycore_consumes_before_saved_lookup(self):
        text = source('SecurityUi.java')
        consume = text.index('LoginDefaultReset.consumePending(context);')
        lookup = text.index('int saved=prefs.getInt(savedKey')
        self.assertLess(consume, lookup)

    def test_clear_scope_is_wechat_and_qq(self):
        text = source('LoginDefaultReset.java')
        self.assertIn('"com.tencent.mm"', text)
        self.assertIn('"com.tencent.mobileqq"', text)
        self.assertIn('getSettingAppType', text)
        self.assertIn('setAskType', text)
        self.assertIn('miapp.clearLoginDefaultsApplied', text)

    def test_clear_is_broadcast_immediately(self):
        main = source('MainActivity.java')
        reset = source('LoginDefaultReset.java')
        hook = source('ProfileHook.java')
        self.assertIn('LoginDefaultReset.ACTION', main)
        self.assertIn('sendBroadcast(clear)', main)
        self.assertIn('static synchronized void install(Context context)', reset)
        self.assertIn('registerReceiver', reset)
        self.assertIn('LoginDefaultReset.install', hook)


if __name__ == '__main__':
    unittest.main()
