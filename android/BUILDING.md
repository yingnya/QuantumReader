# Android 0.4.13 — corresponding source

This is the source of the distributed Android APK for package `com.quantstrato.linkdirect`, version name `0.4.13`, version code 23. This update extends locally verified HAP identity import for compatible Lite Wearable v1000 inner-only BIN packages. The previous update replaced the fixed watch address/fingerprint with user-configured identity and removes developer-ID gating. Transfer scheduling, encoding and persistence algorithms are unchanged. The compatible watch release is 1.0.46 Beta.

## Build
Use JDK 17, Gradle 8.10.2, Android Gradle Plugin 8.6.1 (declared in build.gradle), Android SDK platform 34 (base platform; no extension-specific interfaces are used). Install Android SDK components with the official Android SDK Manager. Set ANDROID_HOME or ANDROID_SDK_ROOT to your own SDK path. From this directory run:

```sh
gradle --version
gradle :app:assembleDebug
```

APK output: app/build/outputs/apk/debug/app-debug.apk. No private signing key is distributed. Gradle can generate/use your local debug key, and SHA-256 of your APK may therefore differ. Do not expect an APK signed with a different key to update an installed release. The previous code 18 APK SHA-256 was `cfd17bf77d1936e398b406492a170c674f2c547bbdea1cda927aa66dc8735568`.

The source is AGPL-3.0; retain LICENSE and upstream attributions in README and Protocol.java. Protocol implementation references HuaSideload (AGPL-3.0, 5c85523f8079c710295bce79bc31d24c619067e5) and the GT3 RFCOMM approach references Gadgetbridge (AGPL-3.0, a0948ee1cbc2a870f91d313f8e37df5f524465f7). See exact links in README.

The EPUB files under tests/bookstore/fixtures are tiny synthetic regression fixtures, not user books. The source tests include simulated controller peers, which do not substitute for physical watch and phone testing. The accompanying watch source is provided separately in the same project.

No local.properties, SDK, Gradle cache, build outputs, app data, credentials, developer UID or private books are included.
