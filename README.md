# Firefox Passwords (Android, local only)

Small offline Android app that decrypts a Firefox profile backup
(`logins.json` + `key4.db`) on the phone itself and exports CSV/TXT.

- No INTERNET permission.
- Optional Primary Password is typed locally in the app.
- Files are picked with the system file picker; output is saved where the
  user chooses.
- Supports legacy pbeWithSha1AndTripleDES-CBC and modern
  PBES2/PBKDF2-HMAC-SHA256/AES-256-CBC key4.db formats.
- minSdk 26, targetSdk 28.

Build: `bash build.sh` (needs Android SDK build-tools + a platform),
or push to GitHub and download the APK artifact from Actions.
