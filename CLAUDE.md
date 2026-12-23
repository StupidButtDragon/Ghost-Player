# Ghost Cable TV

A fork of IMD TV (GPL-3.0, https://github.com/majorleeevil/imd-tv). Kotlin and Compose for Android TV.

## Every update, however small (the owner's standing rule)

1. **Check the original first:** `tools/check-upstream.sh`. Tell the owner in plain words what is new there. Merge it
   (`git merge upstream/main`) unless it is risky or clashes with something they asked for; then ask them. When merging, keep our:
   name, `applicationId`, version, logo and art, Ghost Glass colours, `updateRepo`, README, NOTICE and About credits. Leave
   out their `site/` and Pages workflow. Look for new "IMD TV" text, links and update addresses: `git grep -nE "IMD|majorleeevil|imd-tv"`.
2. **Make the change** they asked for.
3. **Give it a new version:** `tools/bump-version.sh` (patch for fixes, `minor` for features or a merge of a new original
   release), and describe it for users in `CHANGELOG.md`. Never build two different APKs with the same version.
4. **Test and build:** `./gradlew testDebugUnitTest assembleRelease`, signed with the release key, never the debug key.
5. **Hand over** the APK as `ghost-cable-tv-<version>.apk`. Say the version, what changed, and what the check in step 1 found.

## Releases

Pushing a new version to `main` publishes it: `.github/workflows/apk.yml` tests, builds, signs and releases it, and installed
apps offer it within an hour of being opened. Only push to `main` what users should get. It attaches the APK as
`ghost-cable-tv-<version>.apk`, and again as `ghost-cable-tv.apk`, the only name version 1.0.1 looks for.
Downloader code 8877900 (AFTVnews) is meant to point to `releases/latest/download/ghost-cable-tv.apk`: never drop or rename that file.

Never commit the signing key, change `applicationId`, or remove the credit to the original (LICENSE, NOTICE, About).

## The Windows app (`desktop/`)
- Its own Gradle build (`./gradlew -p desktop run|test`); it compiles some of the Android app's files in place (`sharedFiles` in `desktop/build.gradle.kts`), with small stand-ins in `src/shims`. Moving or renaming one of those files breaks it.
- Its version is `appVersion` in `desktop/build.gradle.kts`. `.github/workflows/windows.yml` builds, installs and walks through it on Windows, then makes a **draft** release `windows-v<version>`. Never mark a Windows release as latest: the Android app updates from GitHub's latest release.
- Try it here without a provider: `desktop/ci/provider.py` plus `GHOST_SELF_TEST` (see `SelfTest.kt`).
