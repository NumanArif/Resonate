# Resonate

Personal, ad-free background audio player. A fork of [NewPipe](https://github.com/TeamNewPipe/NewPipe) (GPL-3.0).

- Application ID: `com.na.resonate` (Java namespace stays `org.schabi.newpipe` so upstream merges stay clean)
- Version: `RESONATE_VERSION_CODE` / `RESONATE_VERSION_NAME` in `buildSrc/src/main/kotlin/ProjectConfig.kt` (starts at 1 / 1.0.0)

## One-time: create a signing key (keep it private, back it up)

    keytool -genkeypair -v -keystore ~/resonate-release.jks -alias resonate \
        -keyalg RSA -keysize 4096 -validity 10000

Never commit the keystore. If you lose it you cannot update installed copies.

## Release a new version

1. Merge upstream (when YouTube breaks things):

       git fetch upstream
       git merge upstream/master

2. Raise `RESONATE_VERSION_CODE` (must increase every release) and `RESONATE_VERSION_NAME` in `buildSrc/src/main/kotlin/ProjectConfig.kt`. Merging upstream will conflict on this file whenever upstream changes SDK or version lines: keep your names and take upstream's new SDK numbers.
3. Export the signing variables and run the script:

       export RESONATE_KEYSTORE=$HOME/resonate-release.jks
       export RESONATE_KEYSTORE_PASSWORD=...
       export RESONATE_KEY_ALIAS=resonate
       export RESONATE_KEY_PASSWORD=...
       ./scripts/release.sh

The script builds a signed release APK, writes `update.json` (version code, name, SHA-256) and publishes both to a GitHub release.

## In-app forced update

On every app resume (throttled to once per 5 minutes) the app reads the latest GitHub release of `NumanArif/Resonate`. If `update.json` has a higher version code, a non-dismissable "Update required" dialog is shown. The APK is downloaded only from github.com / githubusercontent.com over HTTPS, its SHA-256 and signing certificate are verified against the installed app, and it is installed with `PackageInstaller`. The first time, Android asks you to allow Resonate to install apps.
