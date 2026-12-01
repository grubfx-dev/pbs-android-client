# PBS Backup Client

Native Android client for **Proxmox Backup Server (PBS)**, wrapping the official Rust
`proxmox-backup-client` binary.

The app streams `/storage/emulated/0` to a PBS datastore over the native PBS HTTP/2 protocol
(port 8007), using PXAR archives, Zstd compression and content-addressed chunk deduplication.

## Disclaimer

This is an independent community project. It is not affiliated with, endorsed by, or sponsored
by [Proxmox Server Solutions GmbH](https://www.proxmox.com). Proxmox and Proxmox Backup Server are trademarks of their
respective owner; the names are used only to describe compatibility.

## Contributing

This project follows [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/)
and [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

Every commit message must match `<type>[optional scope][!]: <description>`:

| Type | Effect on the version |
| --- | --- |
| `feat` | minor bump |
| `fix` | patch bump |
| `BREAKING CHANGE:` footer or `!` | major bump |
| `docs`, `style`, `refactor`, `perf`, `test`, `build`, `ci`, `chore`, `revert` | no bump |

The format is enforced locally by the `commit-msg` hook and again in CI for every pull request.
The shared validation lives in `scripts/validate-commit-message.sh`.

Changes are recorded in [CHANGELOG.md](CHANGELOG.md) under the `Unreleased` heading; the release
workflow moves them into the released section.

### Workflow

```text
develop  ──▶  push  ──▶  pre-release APK + release pull request
   ▲                        │
   └────────────────────────┘  merge into main (history is preserved)
                                │
                                ▼
                          stable release + tag
```

## Screenshots

<table>
  <tr>
    <th>Backup &amp; Log</th>
    <th>Server &amp; Token</th>
    <th>Folders</th>
  </tr>
  <tr>
    <td><img src="docs/screenshots/01-dashboard.png" alt="Backup and log tab" width="420"></td>
    <td><img src="docs/screenshots/02-server-and-token.png" alt="Server and token tab" width="420"></td>
    <td><img src="docs/screenshots/03-folder-selection.png" alt="Folder selection tab" width="420"></td>
  </tr>
</table>

The dashboard shows snapshots returned by the native `proxmox-backup-client`. Repository
credentials and the TLS fingerprint are configured under **Server &amp; Token**. The folder
screen includes top-level shared-storage folders by default; unchecked folders are passed as
`--exclude` patterns in addition to Android's mandatory scoped-storage exclusions.

## Status

| Phase | Scope | State |
| --- | --- | --- |
| 1 (MVP, no root) | Back up shared storage (`/storage/emulated/0`) | implemented |
| 2 (root) | APKs, split-APKs, app data (`/data/data`, `/data/user_de/0`) | TBD — likely not feasible |
| 3 (root) | Restore pipeline with UID remapping and SELinux restorecon | TBD — likely not feasible |

Phases 2 and 3 need root access to read and write `/data/data`, `/data/user_de/0` and
`/data/app`. Without root Android blocks that path entirely, and even with root the
approach depends on Magisk/KernelSU mounting semantics and SELinux policy that are not
guaranteed to work reliably on every device. Whether this is pursued at all is undecided —
phase 1 is the committed scope.

## Architecture

```
app/src/main/
├── AndroidManifest.xml
├── jniLibs/arm64-v8a/libpbsclient.so   # static aarch64 Android build of proxmox-backup-client
├── res/values/strings.xml              # English UI strings
├── res/values-de/strings.xml           # German UI strings
├── res/values/themes.xml               # OLED black launch theme
├── res/xml/locales_config.xml          # per-app language selection
├── res/xml/data_extraction_rules.xml   # excludes the KeyStore protected prefs from backups
└── java/dev/grubfx/pbs/android/client/
    ├── MainActivity.kt                  # Compose host, tabs, permission handling
    ├── data/
    │   ├── PbsConfigRepository.kt       # Android KeyStore AES-256-GCM storage
    │   ├── ExcludeGenerator.kt          # mandatory + user opt-out --exclude patterns
    │   └── LanguageSwitcher.kt          # per-app language via LocaleManager
    ├── engine/
    │   ├── PbsProcessRunner.kt          # ProcessBuilder wrapper, env setup, stream parser
    │   └── BackupForegroundWorker.kt    # CoroutineWorker + ForegroundService + WakeLock
    └── ui/
        ├── BackupViewModel.kt           # survives Activity recreation (e.g. language switch)
        ├── components/LanguageMenu.kt
        ├── screens/                      # dashboard, server config, folder selection
        └── theme/                        # Material 3 colour scheme
```

### How the native binary is executed

Android mounts `/data` with `noexec`, so a binary copied into `filesDir` cannot be executed.
The client is therefore packaged as `libpbsclient.so` in `jniLibs` and extracted to
`context.applicationInfo.nativeLibraryDir` with `r-x` permissions, where `ProcessBuilder` can
run it directly.

Required for that to work:

* `android:extractNativeLibs="true"` (and `packaging { jniLibs { useLegacyPackaging = true } }`)
* `minSdk = 33`

## Native submodules — read-only upstream mirrors

`native/*` are **git submodules pointing at the upstream Proxmox repositories**. They are
treated as read-only mirrors:

* **Never commit changes inside `native/`.** They come from upstream only.
* Every change we need on Android lives in `scripts/patches/<submodule>.patch` and is applied
  by `scripts/build_native_binary.sh` at build time.
* The push URL of each submodule is set to `no_push_allowed`, so an accidental push cannot
  reach upstream.

Updating the submodules:

```bash
git submodule update --init --recursive
git -C native/proxmox fetch origin
git -C native/proxmox merge --ff-only origin/HEAD
```

Afterwards the patches may need to be regenerated, because upstream changes the files they
touch. To check whether a patch still applies:

```bash
git -C native/proxmox-backup apply --check scripts/patches/proxmox-backup.patch
```

If it does not apply, rebase it on the new upstream commit — do not edit the submodule:

```bash
git -C native/proxmox-backup worktree add --detach /tmp/rebase native/proxmox-backup
git -C /tmp/rebase apply --3way scripts/patches/proxmox-backup.patch
# resolve conflicts in /tmp/rebase, then export the result
git -C /tmp/rebase diff HEAD > scripts/patches/proxmox-backup.patch
```

### Current patches

| Submodule | Purpose |
| --- | --- |
| `proxmox` | Android libc/ACL/xattr handling, `android` target support |
| `proxmox-backup` | Ignore `EOPNOTSUPP`/`EACCES` on FUSE mounts, local path overrides for the sibling submodules |
| `proxmox-fuse` | Stub out unsupported FUSE xattr/operations |
| `pxar` | `android` target support in the `Device` impl |

## Building the native binary

Requires the Android NDK and a Rust toolchain with the `aarch64-linux-android` target.

```bash
rustup target add aarch64-linux-android
./scripts/build_native_binary.sh
```

The script applies the patches, cross-compiles `proxmox-backup-client` for
`aarch64-linux-android`, strips it and installs it as
`app/src/main/jniLibs/arm64-v8a/libpbsclient.so`.

## Building the app

```bash
./gradlew assembleDebug
./gradlew assembleRelease
```

### Configuration

Server settings are read from a `.env` file in the repository root at build time and end up in
`BuildConfig`. See `.env.example`:

```
PBS_REPOSITORY=user@pbs!token@100.x.y.z:datastore
PBS_NAMESPACE=android-test
PBS_BACKUP_ID=android-device
PBS_SECRET_TOKEN=xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx
PBS_FINGERPRINT=xx:xx:xx:xx:...
```

The same values can be edited at runtime under *Server & Token*. The API token is stored encrypted
with the Android KeyStore (AES-256-GCM) and is never written to disk in clear text.

`PBS_FINGERPRINT` is needed because Android has no system CA bundle in the path a static
binary expects; pinning the fingerprint avoids that problem.

## Languages

English (default) and German are available. The app declares both in
`res/xml/locales_config.xml`, and the language can be switched in-app via the `EN`/`DE`
button in the app bar. The selection is stored by the system and is also visible under
*System settings → Apps → Languages*.

Adding a language means adding `res/values-<tag>/strings.xml` and the locale to
`res/xml/locales_config.xml`.

## CI

`.github/workflows/release.yml` builds the release APK on every push to `develop` and `main`,
publishes a GitHub release and keeps a `develop → main` release PR open.

`.github/workflows/conventional-commits.yml` validates the commit messages of every pull request
and reminds contributors to update `CHANGELOG.md`.

After a release is merged into `main`, the workflow merges `main` back into `develop` instead of
force pushing it, so the individual conventional commits stay intact and the next release pull
request only contains the new work.
