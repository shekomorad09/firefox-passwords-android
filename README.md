# Firefox Passwords (Android, local only)

Small offline Android app that decrypts a Firefox profile backup
(`logins.json` + `key4.db`) on the phone itself and exports CSV/TXT.

- No INTERNET permission. Nothing is uploaded.
- Optional Primary Password is typed locally in the app.
- Cookies/sessions: import `cookies.sqlite` (moz_cookies) and optional
  `sessionstore.jsonlz4` locally, list domains/URLs with expiry, export
  Netscape `cookies.txt`, EditThisCookie/Cookie-Editor `cookies.json`
  (for Brave/Chromium import extensions) and `links.txt`.
  Links alone do not log you in; import cookies first. Session validity
  is decided by each site and may be expired/revoked. Treat cookies.txt
  as passwords: import then delete, never share.
- minSdk 26, targetSdk 28.

Build: `bash build.sh`, or push to GitHub and download the APK artifact.
