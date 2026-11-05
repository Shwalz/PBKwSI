# Laboratorium 3. OAuth 2.0

Usługa: Google. Środowisko: macOS, Python 3, Flask.

- `./run_lab.sh`: testy, wynik w `logs/lab3.log`.
- `./run_lab.sh live`: aplikacja na `http://127.0.0.1:5000`, wymaga `.env` (wzór: `.env.example`).
- `logs/audit.log`: audyt z logowania na żywo.

## Zadania

1. **Rejestracja.** Projekt w Google Cloud, ekran zgody External w trybie Testing, klient Web application, przekierowanie `http://127.0.0.1:5000/callback`, włączone Calendar API.
2. **Aplikacja.** `app/client.py`, Flask.
3. **Token.** Authorization Code Flow z PKCE. `access_type=offline` i `prompt=consent` wymuszają token odświeżający.
4. **Token odświeżający.** Ważny 6 h (`REFRESH_TTL`), token dostępu 1 h. Po 6 h aplikacja unieważnia token i kończy sesję.
5. **RBAC.** `user`: `profile:read`. `admin`: `profile:read`, `calendar:read`. Rolę nadaje `ADMIN_EMAILS`. Brak uprawnienia daje 403 bez żądania do Google.
6. **Zabezpieczenia.** `state` w przepływie OAuth, token CSRF przy wylogowaniu, tokeny szyfrowane Fernetem, ciasteczko `HttpOnly` i `SameSite=Lax`, nowy identyfikator sesji po logowaniu, unieważnienie tokena przy wylogowaniu, audyt w `logs/audit.log`.

## Wyniki

Na żywo, rola `admin`:

- Wydanie tokenów, ważność tokena odświeżającego 21599 s.
- `userinfo` i Calendar: 200.
- Odświeżenie tokena: `Token Expired`, `Access Token Refreshed`.
- Podrobiony `state`: 400, `CSRF Blocked`.
- `work/tokens.enc` bez tokenów jawnym tekstem.
- Po wylogowaniu: pusty magazyn, `/resources` przekierowuje do logowania, aplikacji nie ma na liście połączonych aplikacji konta Google.

Na żywo, rola `user`, token z zakresem `calendar.readonly`:

- `userinfo`: 200.
- Calendar: 403, `Access Denied (role=user, permission=calendar:read)`.
- Wylogowanie: `Token Revoked`.

Tylko testy z podstawionymi odpowiedziami Google (`app/test_client.py`, 11 testów):

- koniec sesji po 6 h,
- `Login Failed` po odmowie zgody,
- wylogowanie bez tokena CSRF,
- `Token Revoke Failed`.

## Odstępstwa

- Google nie ustawia ważności tokena odświeżającego na 6 h. Limit egzekwuje aplikacja.
- W trybie `live` `ACCESS_TTL=30` skraca token dostępu tylko w aplikacji.
- Ciasteczko bez `Secure`, aplikacja działa lokalnie po HTTP.
