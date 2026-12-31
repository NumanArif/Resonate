# Resonate

Personal, ad-free background audio player. A fork of [NewPipe](https://github.com/TeamNewPipe/NewPipe) (GPL-3.0).

- Application ID: `com.na.resonate` (Java namespace stays `org.schabi.newpipe` so upstream merges stay clean)
- Version: `RESONATE_VERSION_CODE` / `RESONATE_VERSION_NAME` in `buildSrc/src/main/kotlin/ProjectConfig.kt` (starts at 1 / 1.0.0)

## One-time: signing key

The keystore lives at `~/.resonate/resonate-release.jks` (alias `resonate`; copied automatically from `~/Desktop/resonate-release.jks`, because macOS blocks the Gradle daemon from reading files on the Desktop). Back it up outside this machine. If it is lost, installed copies can never update. Never commit it.

Store its password in the macOS Keychain once (nothing is written to disk or to the repo):

    ./scripts/setup-signing.sh

## Release in one command

    ./release                # bump patch, build, sign, create a draft GitHub release
    ./release minor          # or major
    ./release --publish      # publish immediately instead of a draft
    ./release --check        # validate only

It asks for the keystore password on the very first run (Keychain), releases the first version without a bump, and bumps every later one. Commit and push your changes first. The detailed steps below are what it does for you.

## Release a new version (what the command does)

1. Merge upstream when YouTube breaks things (see `migration_decision.md`), then commit and push your changes.
2. Version bump is automatic: add `--bump patch` (or `minor` / `major`) to the release command below. It raises `RESONATE_VERSION_CODE` by 1, updates `RESONATE_VERSION_NAME`, commits `chore: bump version to X` and pushes. The very first release (1.0.0, code 1) needs no bump.
3. Check the environment without building anything:

       ./scripts/release.sh --check

4. Build and create a **draft** release (phones do not see drafts):

       ./scripts/release.sh                   # first release, as is
       ./scripts/release.sh --bump patch      # every later release

5. Install `dist/Resonate_<code>_<version>.apk` on a test phone, check it, then click Publish on the draft in GitHub, or run `./scripts/release.sh --publish` instead of step 4 to publish immediately.

The script reads the password from the Keychain, rebrands, refuses to run on a dirty or unpushed tree or when the version did not increase, builds with the release key, verifies the APK signature with `apksigner`, prints the signer certificate SHA-256 (it must be the same for every release), writes `update.json` and creates the GitHub release.

## In-app forced update

On every app resume (throttled to once per 5 minutes) the app reads the latest GitHub release of `NumanArif/Resonate`. If `update.json` has a higher version code, a non-dismissable "Update required" dialog is shown. The APK is downloaded only from github.com / githubusercontent.com over HTTPS, its SHA-256 and signing certificate are verified against the installed app, and it is installed with `PackageInstaller`. The first time, Android asks you to allow Resonate to install apps.
