# Changelog

All notable changes to this project are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and this project
adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html). The changelog is derived
from [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/): the commit type
determines the section, `feat` bumps the minor and `fix` the patch version.

## [Unreleased]

### Added
- GitHub release check and in-app APK self-updater (`AppUpdater`, `FileProvider`,
  `REQUEST_INSTALL_PACKAGES`) with automatic checks in release builds, a manual update-check
  icon and language icon in the top bar, download progress, and a direct GitHub release link.
- Debug/Release build separation: `applicationIdSuffix = ".debug"` for parallel installation,
  grayscale debug launcher icon and `"PBS Client Debug"` app name under `app/src/debug/res/`,
  runtime `LocalIsDebugBuild` detection, and a red `DEBUG · DEV` top banner in debug builds.

## [0.7.0] - 2026-12-22

### Added
- Pull-to-refresh gesture on the **Snapshots** tab in addition to the Refresh button.

### Changed
- Updated upstream Proxmox submodules (`proxmox-backup` to `4.2.16-3` and `proxmox` to
  `d3875b94`, including IPv6 TLS verification fixes and `proxmox-shared-cache 1.0.1`) and
  rebuilt `libpbsclient.so`.
- Updated Gradle wrapper to `9.9.4`, `androidx.core:core-ktx` to `1.20.0`,
  `androidx.activity:activity-compose` to `1.13.1`, and `org.json` test dependency to `20261213`.

## [0.6.0] - 2026-12-08

### Added
- Dedicated **Snapshots** tab that parses `proxmox-backup-client snapshot list --output-format json`
  and displays snapshots as structured cards with date/time, size, archive list, verification,
  protection, and encryption badges, plus an optional per-device filter when multiple backup IDs
  exist in the namespace.
- Unit tests for `SnapshotParser`.

## [0.5.0] - 2026-12-07

### Added
- New Proxmox-inspired isometric chunk-cube app icon with Android silhouette (`ic_launcher_*`
  and `ic_stat_backup`).
- Lossless in-memory `BackupLogBus` for streaming live backup CLI output to the UI without
  WorkManager `setProgress` drops, plus a **Copy log** action on the dashboard.
- Unit tests for `ExcludeGenerator` and `BackupForegroundWorker.sanitizeForNotification`,
  executed in CI before release builds.

### Changed
- Renamed launcher app label from `PBS Android` to `PBS Client`.
- Updated upstream Proxmox submodules (`proxmox-backup` to `v4.2.15`, `proxmox` to latest)
  and rebuilt `libpbsclient.so`.
- Enabled edge-to-edge display (`enableEdgeToEdge()`) and removed deprecated status/navigation
  bar color attributes from `themes.xml`.
- Updated Compose BOM to `2026.12.00`, aligned `ui-tooling` with the BOM, and updated the
  configuration saved message to reference Android KeyStore instead of
  `EncryptedSharedPreferences`.

### Fixed
- Prevented folder exclusion toggles from wiping the stored API token when the *Server & Token*
  tab had not been opened first.
- Properly loaded and cleared the API token in UI state via `LaunchedEffect(selectedTab)`
  whenever entering or leaving the *Server & Token* tab (including via the dashboard shortcut).
- Fixed active/excluded folder counts on the dashboard when previously excluded folders no
  longer exist on storage.
- Fixed `versionCodeOf()` in `app/build.gradle.kts` so `dev-x.y.z` git tags produce the proper
  numeric `versionCode` instead of falling back to `1`.
- Added `android:fillType="evenOdd"` to `ic_launcher_monochrome.xml` so Material You themed
  icons render the cutout properly.

### Removed
- Removed unused `androidx.security:security-crypto` dependency and unused blocking
  `PbsProcessRunner.checkVersion()`.

## [0.4.0] - 2026-12-01

### Added
- `CHANGELOG.md` following Keep a Changelog, derived from the conventional commits.
- CI workflow that validates the commit messages of every pull request and reminds
  contributors to update the changelog.
- Shared commit message validator in `scripts/validate-commit-message.sh`, used by both the
  local `commit-msg` hook and CI.

### Changed
- The release workflow now merges `main` back into `develop` instead of force pushing it, so
  the individual conventional commits survive a release.
- The semantic version calculation is now explicit and correct: `feat` bumps the minor, `fix`
  the patch and a breaking change the major version.
- Documentation, refactoring, chore, release and merge commits no longer bump the version.
- The commit message hook rejects descriptions that end with a period and requires a
  `BREAKING CHANGE:` footer for breaking changes.

### Fixed
- The version calculation no longer uses the unsupported `patch_pattern` input, which GitHub
  silently ignored.
- The commit body is now searched for the `BREAKING CHANGE:` marker, so breaking changes in the
  footer are detected.
- The release workflow no longer triggers a new release for the merge of `main` back into
  `develop`, which caused an endless release loop.

### Removed
- Nothing yet.

## [0.3.1] - 2026-12-01

### Fixed
- Release builds no longer fail with `Keystore file not set for signing config release` when no
  release keystore is configured; the build falls back to the debug key in that case only.
- The native version check no longer blocks the main thread; it runs on the IO dispatcher.
- All Android Lint findings are resolved: unused strings removed, typography findings fixed
  without altering the CLI flags, and a monochrome layer added to the adaptive icons.
- The theme resources and the data extraction rules are correctly resolved in the manifest.

### Changed
- Replaced the deprecated `TabRow` with `PrimaryTabRow` and the deprecated
  `PasswordVisualTransformation` with `OutlinedSecureTextField`.
- Added `dataExtractionRules` so the KeyStore-protected preferences are excluded from cloud
  backups and device transfers.

## [0.3.0] - 2026-11-30

### Added
- Stop button that cancels a running backup and terminates the native CLI process immediately.
- Persistent foreground notification with live progress, tap-to-open action and a dedicated
  small icon.
- Runtime request for the `POST_NOTIFICATIONS` permission, with a dashboard hint when
  notifications are disabled.
- Folder selection now also lists app media directories under
  `/storage/emulated/0/Android/media/`.

### Changed
- Modularised the UI into dedicated dashboard, server configuration, folder selection and
  language components.
- Moved the permission and folder scan state into the ViewModel so it survives activity
  recreation.
- Backups now run through WorkManager as a foreground service instead of the ViewModel scope.
- Replaced the deprecated `EncryptedSharedPreferences` with native Android KeyStore
  AES-256-GCM encryption.
- Added an OLED black Material 3 theme and a minimal Proxmox-inspired vector icon.

### Fixed
- The PBS secret token is no longer persisted in clear text: the environment signature is
  hashed with SHA-256 and the token is no longer passed through WorkManager input data.
- The backup result is no longer derived from a translated log string, so a successful backup is
  no longer reported as failed in non-English locales.
- `CancellationException` is no longer swallowed, so cancelling a backup stops the native
  process immediately.
- KeyStore failures are surfaced as a user visible error instead of silently losing the token.
- Repository and URL details are redacted from the notification.
- The log buffer is capped at 1000 lines to avoid quadratic list allocations.

## [0.2.1] - 2026-11-30

### Fixed
- The release version computed on `develop` is preserved when the release pull request is
  squash-merged onto `main`.

## [0.2.0] - 2026-11-30

### Added
- English and German user interface with per-app language selection backed by the platform
  locale manager.
- Redacted application screenshots and an independence disclaimer.

### Changed
- Updated the native submodules to upstream 4.2.14.

## [0.1.0] - 2026-11-18

### Added
- Native Android build of `proxmox-backup-client` for ARM64 with upstream patches.
- Multi-tab interface with dashboard, server configuration and folder exclusion.
- Encrypted configuration storage and `.env` based build-time configuration.
- Automated pre-release, release pull request and GitHub release workflow.
- Semantic versioning with a Conventional Commits check in the commit-msg hook.

[Unreleased]: https://github.com/grubfx-dev/pbs-android-client/compare/0.3.1...HEAD
[0.3.1]: https://github.com/grubfx-dev/pbs-android-client/compare/0.3.0...0.3.1
[0.3.0]: https://github.com/grubfx-dev/pbs-android-client/compare/0.2.1...0.3.0
[0.2.1]: https://github.com/grubfx-dev/pbs-android-client/compare/0.2.0...0.2.1
[0.2.0]: https://github.com/grubfx-dev/pbs-android-client/compare/0.1.0...0.2.0
[0.1.0]: https://github.com/grubfx-dev/pbs-android-client/releases/tag/0.1.0
