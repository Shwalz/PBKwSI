import json, os, re, sys, tempfile, time, unittest
from unittest.mock import MagicMock, patch
from urllib.parse import parse_qs, urlparse

TMP = tempfile.mkdtemp()
os.environ.update(GOOGLE_CLIENT_ID="test-id", GOOGLE_CLIENT_SECRET="test-secret", ADMIN_EMAILS="admin@example.test",
                  AUDIT_LOG=f"{TMP}/audit.log", TOKEN_STORE=f"{TMP}/tokens.enc", ACCESS_TTL="0", REFRESH_TTL="21600")
sys.path.insert(0, os.path.dirname(__file__))
import client as c

ACCESS, REFRESH = "access-plaintext", "refresh-plaintext"


def response(data, ok=True):
    r = MagicMock(ok=ok, status_code=200 if ok else 400)
    r.json.return_value = data
    return r


class Flow(unittest.TestCase):
    def setUp(self):
        c.sessions.clear()
        open(c.AUDIT, "w").close()
        self.web = c.app.test_client()
        p = patch.object(c, "requests")
        self.http = p.start()
        self.addCleanup(p.stop)
        self.http.post.return_value = response({"access_token": ACCESS, "refresh_token": REFRESH, "expires_in": 3600,
                                                "token_type": "Bearer", "scope": c.SCOPE})

    def audit(self):
        return open(c.AUDIT).read()

    def login(self, email="user@example.test"):
        self.http.get.return_value = response({"email": email})
        q = parse_qs(urlparse(self.web.get("/login").headers["Location"]).query)
        r = self.web.get(f"/callback?code=abc&state={q['state'][0]}")
        self.assertEqual(r.status_code, 302)
        return q

    def session(self):
        return next(s for s in c.sessions.values() if "tokens" in s)

    def shift(self, **fields):
        s = self.session()
        t = c.get_tokens(s)
        t.update(fields)
        c.set_tokens(s, t)

    def test_authorization_request(self):
        q = self.login()
        self.assertEqual(q["response_type"], ["code"])
        self.assertEqual(q["access_type"], ["offline"])
        self.assertEqual(q["code_challenge_method"], ["S256"])
        self.assertIn("Login Success (role=user)", self.audit())

    def test_refresh_token_lives_six_hours(self):
        self.login()
        left = c.get_tokens(self.session())["refresh_expires_at"] - time.time()
        self.assertAlmostEqual(left, 6 * 3600, delta=5)

    def test_forged_state_rejected(self):
        self.web.get("/login")
        self.assertEqual(self.web.get("/callback?code=abc&state=forged").status_code, 400)
        self.assertIn("CSRF Blocked", self.audit())
        self.http.post.assert_not_called()

    def test_denied_consent_logged(self):
        q = parse_qs(urlparse(self.web.get("/login").headers["Location"]).query)
        self.assertEqual(self.web.get(f"/callback?error=access_denied&state={q['state'][0]}").status_code, 403)
        self.assertIn("Login Failed (access_denied)", self.audit())

    def test_tokens_encrypted_on_disk(self):
        self.login()
        stored = open(c.STORE).read()
        self.assertNotIn(ACCESS, stored)
        self.assertNotIn(REFRESH, stored)

    def test_expired_access_token_refreshed(self):
        self.login()
        self.shift(expires_at=time.time() - 1)
        self.http.post.reset_mock()
        self.http.post.return_value = response({"access_token": "access-new", "expires_in": 3600})
        self.web.get("/resources")
        self.assertEqual(self.http.post.call_args.kwargs["data"]["grant_type"], "refresh_token")
        self.assertEqual(c.get_tokens(self.session())["access_token"], "access-new")
        self.assertEqual(c.get_tokens(self.session())["refresh_token"], REFRESH)
        self.assertIn("Token Expired", self.audit())
        self.assertIn("Access Token Refreshed", self.audit())

    def test_six_hour_limit_ends_session(self):
        self.login()
        self.shift(expires_at=time.time() - 1, refresh_expires_at=time.time() - 1)
        self.http.post.reset_mock()
        r = self.web.get("/resources")
        self.assertEqual(r.status_code, 302)
        self.assertEqual(self.http.post.call_args.args[0], c.REVOKE_URL)
        self.assertFalse(any("tokens" in s for s in c.sessions.values()))
        self.assertIn("Refresh Token Expired", self.audit())

    def test_rbac_user_has_no_calendar(self):
        self.login()
        self.http.get.reset_mock()
        page = self.web.get("/resources").get_data(as_text=True)
        self.assertIn("403 brak uprawnień", page)
        urls = [call.args[0] for call in self.http.get.call_args_list]
        self.assertEqual(urls, [c.USERINFO_URL])
        self.assertIn("Access Denied (role=user", self.audit())

    def test_rbac_admin_reads_calendar(self):
        self.login("admin@example.test")
        self.http.get.reset_mock()
        self.web.get("/resources")
        urls = [call.args[0] for call in self.http.get.call_args_list]
        self.assertEqual(urls, [c.USERINFO_URL, c.CALENDAR_URL])

    def test_logout_requires_csrf_and_removes_tokens(self):
        self.login()
        self.assertEqual(self.web.post("/logout").status_code, 403)
        self.assertTrue(any("tokens" in s for s in c.sessions.values()))
        csrf = re.search(r'name=csrf value="([^"]+)"', self.web.get("/").get_data(as_text=True)).group(1)
        self.http.post.reset_mock()
        self.assertEqual(self.web.post("/logout", data={"csrf": csrf}).status_code, 302)
        self.assertEqual(self.http.post.call_args.args[0], c.REVOKE_URL)
        self.assertEqual(json.load(open(c.STORE)), {})
        self.assertEqual(self.web.get("/resources").status_code, 302)
        self.assertIn("Token Revoked", self.audit())
        self.assertIn("Logout", self.audit())

    def test_failed_revocation_is_logged(self):
        self.login()
        csrf = re.search(r'name=csrf value="([^"]+)"', self.web.get("/").get_data(as_text=True)).group(1)
        self.http.post.return_value = response({}, ok=False)
        self.web.post("/logout", data={"csrf": csrf})
        self.assertIn("Token Revoke Failed", self.audit())


if __name__ == "__main__":
    unittest.main(verbosity=2)
