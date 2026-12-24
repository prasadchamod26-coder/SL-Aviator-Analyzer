# Android automatic updates

The app checks the latest GitHub Release when it opens. If a newer release contains
`app-release.apk`, it offers an in-app download and opens Android's package installer.
Android still requires the user to approve installation.

## One-time signing setup (required)

Android only accepts an in-place update when the new APK is signed with the same
private signing key as the installed app. Never publish this key or commit it to Git.

Create a private upload key on a trusted computer with Android's `keytool`:

```bash
keytool -genkeypair -v -keystore release-key.jks -alias sl-aviator -keyalg RSA -keysize 2048 -validity 10000
base64 -w 0 release-key.jks
```

In GitHub repository Settings -> Secrets and variables -> Actions, add:
- `ANDROID_KEYSTORE_BASE64`: the complete base64 output
- `ANDROID_KEYSTORE_PASSWORD`: keystore password
- `ANDROID_KEY_ALIAS`: `sl-aviator` (or the alias you selected)
- `ANDROID_KEY_PASSWORD`: key password

Keep a secure offline backup of the keystore and passwords. Losing the key means
existing installations cannot be updated in place.

## Publishing a version

Increase `versionCode` and `versionName` in `app/build.gradle.kts`, commit the change,
then push a matching version tag, for example:

```bash
git tag v0.1.1
git push origin v0.1.1
```

The release workflow builds a signed APK and attaches it as `app-release.apk`.
The app then detects it through the GitHub latest-release API.

Do not distribute debug APKs as update releases. Debug builds are for testing only.
