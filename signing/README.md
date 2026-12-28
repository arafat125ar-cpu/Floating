# Release signing (intentionally stored in this public repo)

This project follows the owner's instruction that the signing key and its passwords live inside the public repository so no GitHub Secrets or manual key setup are needed.

- `signing/signing.properties` holds the alias and passwords.
- `signing/release.keystore` is generated once by the GitHub Actions workflow (`.github/workflows/android.yml`) using `keytool` and committed back to `main`.
- Every later release reuses the same keystore so APK updates install over older versions (as long as `versionCode` increases, which the workflow does via `github.run_number`).

**Security warning:** anyone with access to this repository can read the private key and sign APKs that look like they come from this app. This is a deliberate trade-off requested for a personal sideloaded app. Do not reuse this key for anything else.
