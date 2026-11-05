import base64, hashlib, json, os, secrets, time
from datetime import datetime
from urllib.parse import urlencode

import requests
from cryptography.fernet import Fernet
from dotenv import load_dotenv
from flask import Flask, abort, make_response, redirect, render_template_string, request

load_dotenv()
AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth"
TOKEN_URL = "https://oauth2.googleapis.com/token"
REVOKE_URL = "https://oauth2.googleapis.com/revoke"
USERINFO_URL = "https://openidconnect.googleapis.com/v1/userinfo"
CALENDAR_URL = "https://www.googleapis.com/calendar/v3/users/me/calendarList"
CALLBACK = "http://127.0.0.1:5000/callback"
SCOPE = "openid email profile https://www.googleapis.com/auth/calendar.readonly"

CLIENT_ID = os.environ.get("GOOGLE_CLIENT_ID", "")
CLIENT_SECRET = os.environ.get("GOOGLE_CLIENT_SECRET", "")
ADMIN_EMAILS = {e.strip().lower() for e in os.environ.get("ADMIN_EMAILS", "").split(",") if e.strip()}
REFRESH_TTL = int(os.environ.get("REFRESH_TTL", 6 * 3600))
ACCESS_TTL = int(os.environ.get("ACCESS_TTL", 0))
AUDIT = os.environ.get("AUDIT_LOG", "logs/audit.log")
STORE = os.environ.get("TOKEN_STORE", "work/tokens.enc")


ROLE_PERMISSIONS = {"user": {"profile:read"}, "admin": {"profile:read", "calendar:read"}}
RESOURCES = {"Profil (userinfo)": ("profile:read", USERINFO_URL),
             "Kalendarze (Google Calendar)": ("calendar:read", CALENDAR_URL)}

fernet = Fernet(Fernet.generate_key())
sessions = {}
app = Flask(__name__)


def audit(msg):
    os.makedirs(os.path.dirname(AUDIT), exist_ok=True)
    with open(AUDIT, "a") as f:
        f.write(f"{datetime.now():%Y-%m-%d %H:%M} {msg}\n")


def persist():
    os.makedirs(os.path.dirname(STORE), exist_ok=True)
    with open(STORE, "w") as f:
        json.dump({sid: s["tokens"].decode() for sid, s in sessions.items() if "tokens" in s}, f)


def get_tokens(s):
    return json.loads(fernet.decrypt(s["tokens"]))


def set_tokens(s, tokens):
    s["tokens"] = fernet.encrypt(json.dumps(tokens).encode())
    persist()


def session():
    sid = request.cookies.get("sid")
    if sid not in sessions:
        sid = secrets.token_urlsafe(24)
        sessions[sid] = {}
    return sid, sessions[sid]


def reply(resp, sid):
    resp = make_response(resp)
    resp.set_cookie("sid", sid, httponly=True, samesite="Lax")
    return resp


def access_lifetime(expires_in):
    return min(ACCESS_TTL, expires_in) if ACCESS_TTL else expires_in


def revoke(tokens):
    r = requests.post(REVOKE_URL, data={"token": tokens["refresh_token"]})
    audit("Token Revoked" if r.ok else "Token Revoke Failed")


def close_session(s):
    s.pop("tokens", None)
    s.pop("role", None)
    persist()


def valid_access_token(s):
    t = get_tokens(s)
    if time.time() < t["expires_at"]:
        return t["access_token"]
    audit("Token Expired")
    if time.time() >= t["refresh_expires_at"]:
        audit("Refresh Token Expired (6 h limit), session closed")
        revoke(t)
        close_session(s)
        return None
    r = requests.post(TOKEN_URL, data={"grant_type": "refresh_token", "refresh_token": t["refresh_token"],
                                       "client_id": CLIENT_ID, "client_secret": CLIENT_SECRET})
    if not r.ok:
        audit("Token Refresh Failed, session closed")
        close_session(s)
        return None
    new = r.json()
    t["access_token"] = new["access_token"]
    t["expires_at"] = time.time() + access_lifetime(new["expires_in"])
    t["refresh_token"] = new.get("refresh_token", t["refresh_token"])
    set_tokens(s, t)
    audit("Access Token Refreshed")
    return t["access_token"]


HOME = """<!doctype html><meta charset=utf-8><title>Lab 3 OAuth2</title><h1>Lab 3: OAuth 2.0 (Google)</h1>
{% if t %}<p>Rola: <b>{{role}}</b></p>
<ul><li>Token dostępu: {{t.access_token[:10]}}… (typ {{t.token_type}})</li>
<li>Wygasa za: {{access_left}} s</li><li>Token odświeżający wygasa za: {{refresh_left}} s</li>
<li>Zakres: {{t.scope}}</li></ul>
<p><a href="/resources">Zasoby</a></p>
<form method=post action=/logout><input type=hidden name=csrf value="{{csrf}}"><button>Wyloguj</button></form>
{% else %}<a href="/login">Zaloguj przez Google</a>{% endif %}"""

RESOURCES_PAGE = """<!doctype html><meta charset=utf-8><title>Zasoby</title><h1>Zasoby (rola: {{role}})</h1>
{% for name, status, body in rows %}<h3>{{name}}: {{status}}</h3><pre>{{body}}</pre>{% endfor %}
<a href="/">Powrót</a>"""


@app.get("/")
def index():
    sid, s = session()
    csrf = s.setdefault("csrf", secrets.token_urlsafe(16))
    t = get_tokens(s) if "tokens" in s else None
    now = time.time()
    return reply(render_template_string(
        HOME, t=t, role=s.get("role"), csrf=csrf,
        access_left=int(t["expires_at"] - now) if t else 0,
        refresh_left=int(t["refresh_expires_at"] - now) if t else 0), sid)


@app.get("/login")
def login():
    sid, s = session()
    s["state"] = secrets.token_urlsafe(16)
    s["verifier"] = secrets.token_urlsafe(48)
    challenge = base64.urlsafe_b64encode(hashlib.sha256(s["verifier"].encode()).digest()).rstrip(b"=").decode()
    query = urlencode({"response_type": "code", "client_id": CLIENT_ID, "redirect_uri": CALLBACK,
                       "scope": SCOPE, "state": s["state"], "access_type": "offline", "prompt": "consent",
                       "code_challenge": challenge, "code_challenge_method": "S256"})
    return reply(redirect(f"{AUTH_URL}?{query}"), sid)


@app.get("/callback")
def callback():
    sid, s = session()
    state = s.pop("state", None)
    if not state or not secrets.compare_digest(state, request.args.get("state", "")):
        audit("CSRF Blocked (invalid state)")
        abort(400, "invalid state")
    if "error" in request.args:
        audit(f"Login Failed ({request.args['error']})")
        return reply(("Logowanie nieudane: " + request.args["error"], 403), sid)
    r = requests.post(TOKEN_URL, data={"grant_type": "authorization_code", "code": request.args.get("code"),
                                       "redirect_uri": CALLBACK, "client_id": CLIENT_ID,
                                       "client_secret": CLIENT_SECRET, "code_verifier": s.pop("verifier", "")})
    if not r.ok or "refresh_token" not in r.json():
        audit("Login Failed (token exchange rejected)")
        abort(400, "token exchange failed")
    tok = r.json()
    now = time.time()
    tok["expires_at"] = now + access_lifetime(tok["expires_in"])
    tok["refresh_expires_at"] = now + REFRESH_TTL
    tok.pop("id_token", None)
    info = requests.get(USERINFO_URL, headers={"Authorization": "Bearer " + tok["access_token"]})
    email = info.json().get("email", "").lower() if info.ok else ""
    s["role"] = "admin" if email in ADMIN_EMAILS else "user"
    s["csrf"] = secrets.token_urlsafe(16)
    new_sid = secrets.token_urlsafe(24)
    sessions[new_sid] = sessions.pop(sid)
    set_tokens(s, tok)
    audit(f"Login Success (role={s['role']})")
    return reply(redirect("/"), new_sid)


@app.get("/resources")
def resources():
    sid, s = session()
    if "tokens" not in s:
        return reply(redirect("/login"), sid)
    rows = []
    for name, (permission, url) in RESOURCES.items():
        if permission not in ROLE_PERMISSIONS[s["role"]]:
            audit(f"Access Denied (role={s['role']}, permission={permission})")
            rows.append((name, "403 brak uprawnień", ""))
            continue
        token = valid_access_token(s)
        if token is None:
            return reply(redirect("/login"), sid)
        r = requests.get(url, headers={"Authorization": "Bearer " + token})
        rows.append((name, r.status_code, json.dumps(r.json(), ensure_ascii=False, indent=2)))
    return reply(render_template_string(RESOURCES_PAGE, rows=rows, role=s["role"]), sid)


@app.post("/logout")
def logout():
    sid, s = session()
    if not s.get("csrf") or not secrets.compare_digest(s["csrf"], request.form.get("csrf", "")):
        audit("CSRF Blocked (logout)")
        abort(403, "csrf")
    if "tokens" in s:
        revoke(get_tokens(s))
    close_session(s)
    sessions.pop(sid, None)
    persist()
    audit("Logout (tokens deleted)")
    resp = make_response(redirect("/"))
    resp.delete_cookie("sid")
    return resp


if __name__ == "__main__":
    app.run("127.0.0.1", 5000)
