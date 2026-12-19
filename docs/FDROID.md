# Pin for F-Droid

Pin uses the same Android package ID (`com.sonnik.pin`) and version numbers for both distributions. The default Gradle configuration builds the GitHub edition. To build the offline edition with JDK 21 and Android SDK 35, run

```sh
./gradlew -Pfdroid=true :app:assembleRelease
./gradlew -Pfdroid=true :app:testReleaseUnitTest
```

The unsigned APK is written to `app/build/outputs/apk/release/app-release-unsigned.apk`. F-Droid can sign this build with its own key. The build ignores the GitHub signing credentials.

- The offline edition uses the sources in `app/src/fdroid`. Google Play Services and the Google account sign-in code in `app/src/github` are excluded. There is no direct Google Drive integration.
- The manifest removes the internet and package installation permissions. Pin does not check GitHub for updates in this edition. The package manager handles updates.
- The system document picker can open or create a shared Pin.zip file. A document provider chosen by the user may sync that file independently.
- If switching between differently signed packages, export Pin.zip and verify the backup before uninstalling. Keep any archive password. Android prevents in-place updates across different signing keys. Import the backup after installing the other edition. Apps that require the GitHub signing certificate cannot access this edition through signature-protected permissions.

## Checks

```sh
./gradlew -Pfdroid=true :app:dependencies --configuration releaseRuntimeClasspath
aapt dump permissions app/build/outputs/apk/release/app-release-unsigned.apk
```

The runtime dependencies should exclude Google Play Services and Firebase. The permission list should exclude `android.permission.INTERNET` and `android.permission.REQUEST_INSTALL_PACKAGES`.
