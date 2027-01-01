# Release signing

Release signing uses GitHub Actions repository secrets:

- `KEYSTORE_BASE64` — base64-encoded release keystore (single line, no line breaks).
- `KEY_PASSWORD` — password used for both the keystore and its private key.

The workflow (`.github/workflows/android.yml`) decodes the keystore into `$RUNNER_TEMP/release.keystore`, derives the single key alias with `keytool`, and generates `signing/signing.properties` only for that build. Both temporary signing files are deleted in an `if: always()` cleanup step. Never commit the keystore, `signing/signing.properties`, or passwords to the repository.

**Signing key change:** from Build 58 onward, releases use the new key. The old committed key is retired/compromised. Existing users must uninstall the old app before installing a new build because the signature changed; app data will be lost. The old key remains in old git history because history was not rewritten automatically; purging that history is a separate follow-up.
