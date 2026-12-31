# Resonate: migration decisions (read this first, AI agents)

Resonate is a personal fork of NewPipe 0.29.4 (upstream `master`, GPL-3.0-or-later).
Owner: NumanArif. Remotes: `origin` = `NumanArif/Resonate`, `upstream` = `TeamNewPipe/NewPipe`.
Working branch: `resonate` (based on upstream `master`, not `dev`).

## Goal

One use case: connect a phone over Bluetooth and listen to YouTube audio in the background, with no ads, while driving.
NewPipe already provides this (it never loads YouTube's player, so there are no ads). The fork exists to:

1. have its own name, app ID, icon and signing key, installable alongside NewPipe;
2. force-update itself from this repo's GitHub releases;
3. be merged with upstream when YouTube breaks extraction, then re-released.

The work is intentionally a thin patch on top of upstream. Every decision below optimises for painless
`git merge upstream/master`. Do not add features. Do not refactor upstream code.

## Invariants (do not break these)

1. **Application ID is `com.na.resonate`** (`RESONATE_APPLICATION_ID`). Never change it after the first release:
   it ties installed copies, the signing key and the updater together.
2. **Java/Kotlin namespaces stay `org.schabi.newpipe` (app) and `net.newpipe.app` (shared).** They are
   `RESONATE_APP_NAMESPACE` / `RESONATE_SHARED_NAMESPACE` in `buildSrc/src/main/kotlin/ProjectConfig.kt`.
   The names are rebranded, the values are not. Renaming the packages means moving hundreds of source
   folders and rewriting every import, which would make nearly every upstream merge conflict. Users never see
   the namespace. Only do this if the owner explicitly asks.
3. **`RESONATE_VERSION_CODE` must increase on every release** (starts at 1; name starts at `1.0.0`). The updater
   compares version codes only.
4. **Never commit signing material** (`*.jks`, `*.keystore`, `keystore.properties`, passwords). They are in `.gitignore`.
   The signing key is the only thing that authorises updates; losing it means installed copies cannot update.
5. **User-visible text must say Resonate, never NewPipe.** Re-run `python3 scripts/rebrand.py` after every upstream merge
   and before every release (see "After merging upstream").
6. **No new analytics, ad or telemetry SDKs.** No broad permissions. No code that sends data anywhere except
   YouTube (via the extractor) and `api.github.com` / `github.com` for updates.
7. Source code comments: leave upstream comments and SPDX/copyright headers alone (GPL requires them).

## What changed and why

### 1. Identity and versions
| File | Change | Why |
|---|---|---|
| `buildSrc/src/main/kotlin/ProjectConfig.kt` | All constants renamed `NEWPIPE_*` to `RESONATE_*`; added `RESONATE_APPLICATION_ID = "com.na.resonate"`; version 1.0.0 / code 1; namespaces kept as values | Owner wanted no NewPipe naming; app ID must differ from NewPipe |
| `app/build.gradle.kts` | `applicationId = RESONATE_APPLICATION_ID`; `namespace` unchanged; `app_name` resValue "Resonate" (debug: "Resonate Debug"); `RESONATE_UPDATE_REPO` BuildConfig field; `resonate` added to `defaultBranches` so debug builds are `com.na.resonate.debug` | Rename with minimal diff |
| `shared/build.gradle.kts`, `desktopApp/build.gradle.kts` | Only constant renames | Follow ProjectConfig |
| `gradle/libs.versions.toml` | `agp = "9.4.0"` (upstream has 9.5.3) | Owner's Android Studio supports AGP only up to 9.4.0. Verified `assembleDebug` works. Restore upstream's value once Studio is updated |

### 2. Signing and release
- `app/build.gradle.kts` has a `resonateRelease` signing config read from `RESONATE_KEYSTORE`,
  `RESONATE_KEYSTORE_PASSWORD`, `RESONATE_KEY_ALIAS`, `RESONATE_KEY_PASSWORD` (Gradle properties or env vars).
  Release builds use it only when `RESONATE_KEYSTORE` is set.
- Keystore: `~/.resonate/resonate-release.jks` (never inside Desktop/Documents: macOS privacy blocks the Gradle daemon, "Operation not permitted"), alias `resonate` (override with `RESONATE_KEYSTORE`). The password is stored in
  the macOS Keychain (service `resonate-keystore-password`, optional `resonate-key-password`) by `scripts/setup-signing.sh`.
  Agents must never ask for, print, log or write the password, and must never run `setup-signing.sh` on the owner's behalf.
- `scripts/release.sh [--bump patch|minor|major] [--publish] [--check]` is the only supported way to release. It reads the
  Keychain, runs `rebrand.py`, requires a clean and pushed tree, then (with `--bump`) raises `RESONATE_VERSION_CODE` by 1,
  updates `RESONATE_VERSION_NAME`, commits `chore: bump version to X` and pushes. It requires a new tag and a higher version
  code than the latest GitHub release (read from the release's `update.json`), builds `assembleRelease`,
  verifies the APK with `apksigner`, prints the signer certificate SHA-256, writes `dist/update.json`
  (versionCode, versionName, apk, SHA-256) and runs `gh release create` as a draft (default) or published (`--publish`).
  Drafts are invisible to the in-app updater, so the owner can test the APK before publishing.
- `./release` (repo root) is the owner's one-command entry point. It runs `scripts/setup-signing.sh` on first use, releases
  the first version without a bump, then calls `scripts/release.sh --bump <patch|minor|major>`. It is deliberately a shell
  wrapper and not a Gradle task: a Gradle task would run Gradle inside Gradle, and the version constants live in `buildSrc`
  (compiled before the build starts), so a bump during the build would not be picked up.
- `RESONATE.md` documents the owner's steps.

### 3. Hardening (from a security review of NewPipe's source)
- `AndroidManifest.xml`: `allowBackup="false"`; removed `SYSTEM_ALERT_WINDOW` (popup player is therefore unavailable,
  accepted: not needed for the use case and a phishing/tapjacking enabler); `WRITE_EXTERNAL_STORAGE` limited to
  `maxSdkVersion="28"`; added `REQUEST_INSTALL_PACKAGES` (needed by the updater).
- Findings left as is (low risk): unrestricted `ObjectInputStream` in `us/shandian/giga/util/Utility.java` reading the
  app's own private download-state file; debug logs containing search queries.
- NewPipe's own update checker (`NewVersionWorker`, `ReleaseVersionUtil`) is left in place but is inert: it only runs
  when the APK is signed with NewPipe's certificate, which Resonate never is. Do not enable it.

### 4. Forced in-app updater (`app/src/main/java/com/na/resonate/update/`)
- `UpdateGate` (called from `MainActivity.onResume`, throttled to once per 5 minutes) asks `UpdateChecker`
  for the latest release of `BuildConfig.RESONATE_UPDATE_REPO` (`NumanArif/Resonate`).
- `UpdateChecker` reads `releases/latest`, finds the `update.json` asset, reads `{versionCode, versionName, apk, sha256}`.
  HTTP is OkHttp with manual redirects: HTTPS only, hosts limited to `api.github.com`, `github.com`, `*.githubusercontent.com`.
- If `versionCode` is higher than the installed one, `UpdateRequiredActivity` (dialog theme, back and outside-tap disabled)
  shows one "Update now" button. It downloads into `getExternalFilesDir()/updates`, then verifies, in order:
  SHA-256 matches `update.json`; package name equals ours; version code equals the announced one; signing certificate
  hashes equal the installed app's. Only then it installs through `PackageInstaller` (session API) and handles the
  confirmation intent. First use sends the user to "Install unknown apps" for Resonate.
- The activity is registered in the manifest as `com.na.resonate.update.UpdateRequiredActivity` (exported=false).
- Limits (by design): cannot stop the user force-closing the app; a debug-signed install rejects a release-signed update
  (signature mismatch), so test updates with release builds only.
- Repo must stay public (the API is called unauthenticated). Never embed a GitHub token in the APK.

### 5. Branding
- **Strings:** `scripts/rebrand.py` replaces the word `NewPipe` with `Resonate` inside text of
  `app/src/main/res/values*/strings.xml` and `shared/src/commonMain/composeResources/values*/strings.xml`
  (all locales, including inflected forms such as Swedish `NewPipes`). It skips XML comments, URLs, `TeamNewPipe`,
  `Team NewPipe`, `NewPipe e.V.`, `NewPipe Extractor` / `NewPipeExtractor`. It also edits a fixed list of literals
  (default download folder `Resonate`, backup file prefix `ResonateData-`, blank page title, app license entry in the
  About screen). The script is idempotent; re-run it freely.
- **Where the 403 notification comes from:** the "NewPipe encountered an error, tap to report" notification is
  `error_report_notification_title` (used by `ErrorUtil.createNotification`); it is now "Resonate encountered an error...".
  The HTTP 403 texts (`player_http_403`, `youtube_player_http_403`) contain no app name.
- **Icons:** launcher is an adaptive icon (`drawable/ic_resonate_background.xml`, `ic_resonate_foreground.xml`,
  `mipmap-anydpi-v26/ic_launcher.xml`) plus legacy PNGs `mipmap-*/ic_launcher.png`. Master art:
  `assets/branding/resonate-logo.svg` / `.png`. `ic_launcher_background` colour is `#6D2FDB`.
  Notification small icons keep their upstream resource names (`ic_newpipe_triangle_white`, `ic_newpipe_update`) so no code
  changes are needed; the old density PNGs were deleted and replaced by vectors in `drawable/`.
  Splash (`drawable/splash_background.xml`, `drawable-night/...`) and TV banner (`mipmap-xhdpi/newpipe_tv_banner.png`)
  were replaced with Resonate art.

## Things that still say "NewPipe" on purpose

Do not "fix" these; they are legal attribution or internal identifiers:
- SPDX/copyright headers in source files, `LICENSE`, and the `NewPipe e.V.` credits.
- Package names `org.schabi.newpipe` and `net.newpipe.app`, and class/resource names such as `NewPipeDatabase`,
  `NewPipeSettings`, `NewPipeTextView`, `ic_newpipe_*`, `newpipe_tv_banner`, `drawer_header_newpipe_*`.
- Library names and links: `NewPipeExtractor`, `Team NewPipe`, `https://github.com/TeamNewPipe/...`, `newpipe.net` URLs
  and the upstream donation / website links in the About screen (they point at the upstream project).
- Test fixtures in `shared/src/commonTest` and iOS/desktop sources (not shipped in the Android app).
- Internal log tags.

## After merging upstream (checklist)

1. `git fetch upstream && git merge upstream/master` (use `upstream/master`, the release branch).
2. Expect conflicts only in: `buildSrc/src/main/kotlin/ProjectConfig.kt` (keep our `RESONATE_*` names and
   `1.0.0`/code values; take upstream's new SDK numbers), `gradle/libs.versions.toml` (keep `agp` at what Android
   Studio supports; take everything else), `app/build.gradle.kts`, `AndroidManifest.xml`, `MainActivity.java`, and
   translated `strings.xml` files (take upstream's, then re-run the rebrand script).
3. `python3 scripts/rebrand.py`.
4. Confirm: `grep -rn "NEWPIPE_" --include=*.kts --include=*.kt buildSrc app shared desktopApp` shows no use of removed constants.
5. Build: `JAVA_HOME=<JDK 21> ./gradlew :app:assembleDebug` (this also runs ktlint and checkstyle).
6. Verify the APK: `aapt2 dump badging` shows package `com.na.resonate.debug`, label "Resonate Debug";
   `aapt2 dump strings ... | grep NewPipe` shows only the upstream GitHub URL.
7. Commit and push the merge, then release with `./release` (it bumps the version automatically; never hand-edit
   the version lines or export signing variables).

## Build and environment notes
- JDK 21 required (`JAVA_HOME=/Users/narif/Library/Java/JavaVirtualMachines/openjdk-21.0.2/Contents/Home`), Android SDK
  at `~/Library/Android/sdk` (`local.properties` is gitignored), compileSdk 37.
- The build enforces ktlint (`runKtlint`) and checkstyle on `assembleDebug`; new Kotlin must pass (e.g. functions whose
  body fits the signature line must use block bodies, blank lines between multi-line `when` branches).
- Cloned from GitHub with full history (needed for merges). Do not shallow-clone.

## Status and open items
- Verified: debug build succeeds, APK shows `com.na.resonate.debug`, "Resonate Debug", 1.0.0 (1).
- Done: signing keystore created by the owner at `~/Desktop/resonate-release.jks`; release tooling written (`./release`,
  `scripts/release.sh`, `scripts/setup-signing.sh`).
- Not verified: a full `./release` run, updater on a real device, Bluetooth/car playback, Android Auto.
- Open: first release (v1.0.0) and first manual install; test the updater with a v1.0.1.
- Decided: keep the internal namespaces `org.schabi.newpipe` and `net.newpipe.app` (owner confirmed).
- Never commit or push without the owner's request.
