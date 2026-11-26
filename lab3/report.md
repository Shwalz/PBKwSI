# Laboratorium 3. Delegowanie autoryzacji w OAuth 2.0

Usługa OAuth 2.0: Google. Środowisko: macOS, Python 3.9, Flask 3.0.

Zrzuty ekranu (Rys. 1–13) zawierają dane konta Google, dlatego są tylko w wersji PDF raportu przekazanej prowadzącemu. To repozytorium jest publiczne.

## Uruchomienie

```bash
cp .env.example .env
./run_lab.sh
./run_lab.sh live
```

W `.env` trzeba wpisać `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` i `ADMIN_EMAILS`. `./run_lab.sh` uruchamia testy i zapisuje wynik w `logs/lab3.log`. `./run_lab.sh live` uruchamia aplikację na `http://127.0.0.1:5000`.

`run_lab.sh` tworzy środowisko `.venv` i instaluje pakiety z `requirements.txt`: `flask`, `requests`, `cryptography`, `python-dotenv`. W trybie `live` ustawia `ACCESS_TTL=30`, więc token dostępu jest w aplikacji ważny 30 s i odświeżanie widać od razu.

## Pliki

| Plik | Zawartość |
|---|---|
| `app/client.py` | aplikacja webowa: kontroler HTTP, przepływ OAuth, RBAC, audyt |
| `app/test_client.py` | 11 testów z podstawionymi odpowiedziami Google |
| `.env.example` | wzór konfiguracji; `.env` z sekretem nie jest w repozytorium |
| `logs/audit.log` | audyt z logowania na żywo |
| `logs/lab3.log` | wynik testów |

## Zadanie 1. Rejestracja aplikacji

W Google Cloud Console utworzyłem projekt `PBKwSI Lab3 OAuth` i skonfigurowałem Google Auth Platform:

- **Branding:** nazwa aplikacji `PBKwSI Lab3 Web App`, adres e-mail pomocy.
- **Audience:** typ External, status Testing. Logować się mogą tylko konta z listy użytkowników testowych, dlatego dodałem do niej swoje konto (Rys. 2).
- **Clients:** klient `lab3-web-client` typu Web application, autoryzowany URI przekierowania `http://127.0.0.1:5000/callback` (Rys. 1).
- **APIs:** włączone Google Calendar API (Rys. 3). Lista kalendarzy jest zasobem dostępnym tylko dla roli `admin`.
- **Data Access:** zadeklarowane zakresy `openid`, `userinfo.email`, `userinfo.profile` i wrażliwy `calendar.readonly` (Rys. 4).

Bez deklaracji w Data Access Google przestał wydawać `calendar.readonly`: 19.11 trzy logowania zwróciły token tylko z zakresami `openid email profile`, mimo że aplikacja prosiła o kalendarz. Po dodaniu zakresów Google znów wydał token z `calendar.readonly` (Rys. 6).

Po rejestracji Google wydał identyfikator klienta i sekret. Aplikacja odczytuje je z pliku `.env` (`client.py:10`, `client.py:19-20`):

```python
load_dotenv()
CLIENT_ID = os.environ.get("GOOGLE_CLIENT_ID", "")
CLIENT_SECRET = os.environ.get("GOOGLE_CLIENT_SECRET", "")
```

**Rys. 1.** Klient OAuth `lab3-web-client` z URI przekierowania.

**Rys. 2.** Ekran Audience: typ External, limit użytkowników trybu Testing i lista użytkowników testowych.

**Rys. 3.** Google Calendar API w stanie Enabled.

**Rys. 4.** Data Access: zakresy niewrażliwe i wrażliwy `calendar.readonly`.

## Zadanie 2. Aplikacja webowa

`app/client.py` to aplikacja Flask. Kontroler ma pięć tras:

| Trasa | Metoda | Działanie |
|---|---|---|
| `/` | GET | strona główna: rola, dane tokena, przyciski |
| `/login` | GET | krok A: przekierowanie do Google |
| `/callback` | GET | kroki C–E: odbiór kodu i wymiana na tokeny |
| `/resources` | GET | zadanie 5: pobranie zasobów według roli |
| `/logout` | POST | zadanie 6: unieważnienie i usunięcie tokenów |

Adresy punktów końcowych Google są stałymi (`client.py:11-17`):

```python
AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth"
TOKEN_URL = "https://oauth2.googleapis.com/token"
REVOKE_URL = "https://oauth2.googleapis.com/revoke"
USERINFO_URL = "https://openidconnect.googleapis.com/v1/userinfo"
CALENDAR_URL = "https://www.googleapis.com/calendar/v3/users/me/calendarList"
CALLBACK = "http://127.0.0.1:5000/callback"
SCOPE = "openid email profile https://www.googleapis.com/auth/calendar.readonly"
```

Żądania HTTP do Google wysyła biblioteka `requests`. Widoki HTML są szablonami Jinja w stałych `HOME` i `RESOURCES_PAGE` (`client.py:112-123`). Jinja domyślnie stosuje escaping, więc dane z Google nie mogą wstrzyknąć kodu HTML do strony.

### Sesja użytkownika

Stan sesji jest po stronie serwera, w słowniku `sessions`. Przeglądarka dostaje tylko losowy identyfikator `sid` (`client.py:58-69`):

```python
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
```

- `secrets.token_urlsafe(24)` daje 192 bity losowości z kryptograficznego generatora.
- `HttpOnly` blokuje odczyt ciasteczka z JavaScriptu.
- `SameSite=Lax` sprawia, że przeglądarka nie dołącza ciasteczka do żądań POST z obcych stron.

**Rys. 5.** Strona główna przed zalogowaniem.

## Zadanie 3. Pobranie tokena (Authorization Code Flow)

### Krok A: żądanie autoryzacji (`/login`, `client.py:138-147`)

```python
s["state"] = secrets.token_urlsafe(16)
s["verifier"] = secrets.token_urlsafe(48)
challenge = base64.urlsafe_b64encode(hashlib.sha256(s["verifier"].encode()).digest()).rstrip(b"=").decode()
query = urlencode({"response_type": "code", "client_id": CLIENT_ID, "redirect_uri": CALLBACK,
                   "scope": SCOPE, "state": s["state"], "access_type": "offline", "prompt": "consent",
                   "code_challenge": challenge, "code_challenge_method": "S256"})
return reply(redirect(f"{AUTH_URL}?{query}"), sid)
```

| Parametr | Znaczenie |
|---|---|
| `response_type=code` | Authorization Code Flow: Google zwraca kod, nie token |
| `client_id`, `redirect_uri` | identyfikator i adres powrotu z rejestracji (zadanie 1) |
| `scope` | żądane zasoby: profil, e-mail, odczyt kalendarzy |
| `state` | losowa wartość zapisana w sesji, ochrona przed CSRF |
| `access_type=offline` | Google wydaje token odświeżający |
| `prompt=consent` | ekran zgody przy każdym logowaniu, a z nim nowy token odświeżający |
| `code_challenge`, `S256` | PKCE (RFC 7636): skrót SHA-256 losowego `verifier` |

### Krok B: uwierzytelnienie i zgoda

Google uwierzytelnia użytkownika i pyta o zgodę na zakresy z `scope`. Aplikacja jest w trybie Testing, więc Google pokazuje też ostrzeżenie o niezweryfikowanej aplikacji.

### Kroki C–E: kod i token (`/callback`, `client.py:150-179`)

Google przekierowuje przeglądarkę na `/callback?code=...&state=...`. Aplikacja najpierw porównuje `state` z wartością z sesji:

```python
state = s.pop("state", None)
if not state or not secrets.compare_digest(state, request.args.get("state", "")):
    audit("CSRF Blocked (invalid state)")
    abort(400, "invalid state")
```

`pop` usuwa `state` z sesji, więc każdej wartości można użyć tylko raz. `compare_digest` porównuje napisy w stałym czasie. Jeśli użytkownik odmówił zgody, Google zwraca `error=access_denied` i aplikacja zapisuje `Login Failed`.

Następnie aplikacja wymienia kod na tokeny na serwerze, bez udziału przeglądarki:

```python
r = requests.post(TOKEN_URL, data={"grant_type": "authorization_code", "code": request.args.get("code"),
                                   "redirect_uri": CALLBACK, "client_id": CLIENT_ID,
                                   "client_secret": CLIENT_SECRET, "code_verifier": s.pop("verifier", "")})
```

Google sprawdza sekret klienta, zgodność `redirect_uri` z krokiem A i to, czy SHA-256 z `code_verifier` daje `code_challenge`. Odpowiedź zawiera `access_token`, `token_type: Bearer`, `expires_in`, `refresh_token` i `scope`. Aplikacja dopisuje do niej dwa terminy:

```python
tok["expires_at"] = now + access_lifetime(tok["expires_in"])
tok["refresh_expires_at"] = now + REFRESH_TTL
tok.pop("id_token", None)
```

Na koniec aplikacja pobiera adres e-mail z `userinfo`, ustala rolę (zadanie 5), tworzy nowy `sid` i nowy token CSRF, zapisuje zaszyfrowane tokeny i przekierowuje na `/`. Nowy `sid` po zalogowaniu chroni przed atakiem session fixation.

**Rys. 6.** Strona główna po zalogowaniu: rola `admin`, początek tokena dostępu, typ `Bearer`, czasy ważności, zakres.

## Zadanie 4. Token odświeżający

Czasy życia tokenów są ustawione w `client.py:22-23`:

```python
REFRESH_TTL = int(os.environ.get("REFRESH_TTL", 6 * 3600))
ACCESS_TTL = int(os.environ.get("ACCESS_TTL", 0))
```

- Token odświeżający jest ważny 6 h, czyli 21600 s.
- Token dostępu ma czas `expires_in` z Google (3600 s). Gdy ustawiono `ACCESS_TTL`, aplikacja przyjmuje krótszy z tych dwóch czasów (`access_lifetime`, `client.py:72-73`).

Google nie pozwala ustawić ważności tokena odświeżającego, więc limit 6 h egzekwuje aplikacja. Każde użycie tokena dostępu przechodzi przez `valid_access_token` (`client.py:87-109`):

```python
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
    ...
    t["access_token"] = new["access_token"]
    t["expires_at"] = time.time() + access_lifetime(new["expires_in"])
    t["refresh_token"] = new.get("refresh_token", t["refresh_token"])
    set_tokens(s, t)
    audit("Access Token Refreshed")
```

1. Token dostępu jest ważny: funkcja go zwraca.
2. Token wygasł, a od logowania minęło mniej niż 6 h: aplikacja wysyła `grant_type=refresh_token` i zapisuje nowy token dostępu. Termin `refresh_expires_at` się nie zmienia, więc odświeżanie nie przedłuża sesji ponad 6 h od logowania.
3. Minęło 6 h: aplikacja unieważnia token odświeżający w Google, usuwa tokeny i kieruje użytkownika do ponownego logowania.

**Rys. 7.** Token dostępu po upływie 30 s (ujemny czas ważności).

**Rys. 8.** Strona po odświeżeniu: nowy token dostępu ważny 30 s, czas tokena odświeżającego liczony dalej od logowania.

## Zadanie 5. Zasoby i RBAC

Model RBAC to dwie tabele (`client.py:28-30`): rola ma zbiór uprawnień, a każdy zasób wymaga jednego uprawnienia.

```python
ROLE_PERMISSIONS = {"user": {"profile:read"}, "admin": {"profile:read", "calendar:read"}}
RESOURCES = {"Profil (userinfo)": ("profile:read", USERINFO_URL),
             "Kalendarze (Google Calendar)": ("calendar:read", CALENDAR_URL)}
```

| Rola | `profile:read` | `calendar:read` |
|---|---|---|
| `user` | tak | nie |
| `admin` | tak | tak |

Rolę nadaje `/callback` na podstawie adresu e-mail z Google i listy `ADMIN_EMAILS` z `.env` (`client.py:171-173`):

```python
info = requests.get(USERINFO_URL, headers={"Authorization": "Bearer " + tok["access_token"]})
email = info.json().get("email", "").lower() if info.ok else ""
s["role"] = "admin" if email in ADMIN_EMAILS else "user"
```

`/resources` (`client.py:182-198`) sprawdza uprawnienie przed każdym żądaniem do Google:

```python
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
```

Token jest przesyłany w nagłówku `Authorization: Bearer` (RFC 6750). Rola `user` miała token z zakresem `calendar.readonly` (Rys. 10), a mimo to nie zobaczyła kalendarzy: zablokował je RBAC aplikacji, a żądanie do Google nie zostało wysłane (Rys. 11).

**Rys. 9.** Zasoby dla roli `admin`: profil i lista kalendarzy, oba z kodem 200.

**Rys. 10.** Strona główna w roli `user`: token ma zakres `calendar.readonly`.

**Rys. 11.** Zasoby dla roli `user`: profil z kodem 200, kalendarze `403 brak uprawnień`.

## Zadanie 6. Zabezpieczenie tokena

### Szyfrowanie tokenów (`client.py:32`, `client.py:43-55`)

```python
fernet = Fernet(Fernet.generate_key())

def persist():
    with open(STORE, "w") as f:
        json.dump({sid: s["tokens"].decode() for sid, s in sessions.items() if "tokens" in s}, f)

def set_tokens(s, tokens):
    s["tokens"] = fernet.encrypt(json.dumps(tokens).encode())
    persist()
```

Tokeny są szyfrowane Fernetem (AES-128-CBC z HMAC-SHA256) w pamięci i w pliku `work/tokens.enc`. Klucz powstaje przy starcie procesu i nie trafia na dysk. Wyciek pliku nie ujawnia tokenów, a restart serwera unieważnia wszystkie sesje.

### Ochrona przed CSRF

- **Logowanie:** parametr `state` (zadanie 3). Podrobiony `state` daje kod 400 (Rys. 12).
- **Wylogowanie:** wymaga żądania POST z tokenem CSRF, który strona główna osadza w ukrytym polu formularza (`client.py:118`). Kontroler porównuje go z wartością z sesji (`client.py:204-206`):

```python
if not s.get("csrf") or not secrets.compare_digest(s["csrf"], request.form.get("csrf", "")):
    audit("CSRF Blocked (logout)")
    abort(403, "csrf")
```

Obca strona nie zna tokena CSRF, więc nie wyloguje użytkownika. Dodatkowo chroni `SameSite=Lax`.

**Rys. 12.** `/callback` z podrobionym `state`: 400 Bad Request.

### Usuwanie tokena po wylogowaniu (`client.py:76-84`, `client.py:207-215`)

```python
def revoke(tokens):
    r = requests.post(REVOKE_URL, data={"token": tokens["refresh_token"]})
    audit("Token Revoked" if r.ok else "Token Revoke Failed")
```

Wylogowanie:

1. unieważnia token odświeżający w Google (RFC 7009); Google unieważnia też powiązane tokeny dostępu,
2. usuwa tokeny i rolę z sesji (`close_session`),
3. usuwa sesję i zapisuje magazyn bez niej,
4. kasuje ciasteczko `sid`.

Po wylogowaniu aplikacja znika z listy połączonych aplikacji konta Google.

**Rys. 13.** Strona główna po wylogowaniu.

### Audyt (`client.py:37-40`)

```python
def audit(msg):
    with open(AUDIT, "a") as f:
        f.write(f"{datetime.now():%Y-%m-%d %H:%M} {msg}\n")
```

| Zdarzenie | Miejsce |
|---|---|
| `Login Success (role=...)` | `/callback`, po wydaniu tokenów |
| `Login Failed (...)` | `/callback`, odmowa zgody lub błąd wymiany kodu |
| `CSRF Blocked (...)` | `/callback` (zły `state`), `/logout` (zły token CSRF) |
| `Token Expired` | `valid_access_token`, wygasły token dostępu |
| `Access Token Refreshed` | `valid_access_token`, po odświeżeniu |
| `Refresh Token Expired (6 h limit)` | `valid_access_token`, po 6 h |
| `Access Denied (role=..., permission=...)` | `/resources`, brak uprawnienia |
| `Token Revoked`, `Token Revoke Failed` | `revoke`, odpowiedź Google |
| `Logout (tokens deleted)` | `/logout` |

Dziennik z logowań na żywo (`logs/audit.log`, fragment z 19.11, z którego pochodzą zrzuty):

```
2026-11-19 17:01 Login Success (role=admin)
2026-11-19 17:01 Token Expired
2026-11-19 17:01 Access Token Refreshed
2026-11-19 17:01 CSRF Blocked (invalid state)
2026-11-19 17:02 Token Revoked
2026-11-19 17:02 Logout (tokens deleted)
2026-11-19 17:03 Login Success (role=user)
2026-11-19 17:03 Access Denied (role=user, permission=calendar:read)
2026-11-19 17:03 Token Revoked
2026-11-19 17:03 Logout (tokens deleted)
```

Wcześniejsze wpisy z 19.11 (16:57–17:00) to trzy logowania bez zakresu kalendarza przed uzupełnieniem Data Access. Wpisy z 5.11 pochodzą z pierwszego przebiegu. `Logout (tokens deleted and revoked)` to komunikat z wersji sprzed dodania kontroli odpowiedzi Google w `revoke`.

## Testy

`app/test_client.py` podstawia moduł `requests` obiektem `MagicMock` i wywołuje trasy przez `app.test_client()` Flaska. Testy sprawdzają te przypadki, których nie da się łatwo pokazać na żywo:

| Test | Sprawdza |
|---|---|
| `test_authorization_request` | parametry kroku A: `response_type`, `access_type`, PKCE |
| `test_refresh_token_lives_six_hours` | `refresh_expires_at` = logowanie + 6 h |
| `test_forged_state_rejected` | 400 i brak żądania do Google przy złym `state` |
| `test_denied_consent_logged` | `Login Failed (access_denied)` |
| `test_tokens_encrypted_on_disk` | brak tokenów jawnym tekstem w `work/tokens.enc` |
| `test_expired_access_token_refreshed` | `grant_type=refresh_token`, nowy token dostępu, stary token odświeżający |
| `test_six_hour_limit_ends_session` | po 6 h unieważnienie i koniec sesji bez odświeżania |
| `test_rbac_user_has_no_calendar` | rola `user`: 403 i brak żądania do Calendar |
| `test_rbac_admin_reads_calendar` | rola `admin`: żądania do `userinfo` i Calendar |
| `test_logout_requires_csrf_and_removes_tokens` | 403 bez CSRF; z CSRF unieważnienie i pusty magazyn |
| `test_failed_revocation_is_logged` | `Token Revoke Failed` przy błędzie Google |

Wynik (`logs/lab3.log`): `Ran 11 tests ... OK`.

## Odstępstwa od instrukcji

- Google nie ustawia ważności tokena odświeżającego na 6 h. Limit egzekwuje aplikacja (zadanie 4).
- `ACCESS_TTL=30` w trybie `live` skraca token dostępu tylko w aplikacji. Token wydany przez Google jest ważny 1 h.
- Ciasteczko nie ma flagi `Secure`, bo aplikacja działa lokalnie po HTTP.
