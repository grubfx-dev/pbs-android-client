#!/usr/bin/env bash
set -euo pipefail

# Script to build proxmox-backup-client native binary for Android ARM64
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"

# Detect Android NDK
NDK_PATH="${ANDROID_NDK_HOME:-${ANDROID_HOME:-$HOME/Android/Sdk}/ndk/29.0.14206865}"
if [ ! -d "$NDK_PATH" ]; then
    NDK_PATH=$(find "${ANDROID_HOME:-$HOME/Android/Sdk}/ndk" -maxdepth 1 -mindepth 1 | sort -V | tail -n 1)
fi

if [ -z "$NDK_PATH" ] || [ ! -d "$NDK_PATH" ]; then
    echo "Error: Android NDK not found. Please set ANDROID_NDK_HOME."
    exit 1
fi

echo "==> Using Android NDK at: ${NDK_PATH}"

# Toolchain paths
TOOLCHAIN="${NDK_PATH}/toolchains/llvm/prebuilt/linux-x86_64/bin"
export CC_aarch64_linux_android="${TOOLCHAIN}/aarch64-linux-android33-clang"
export AR_aarch64_linux_android="${TOOLCHAIN}/llvm-ar"
export RANLIB_aarch64_linux_android="${TOOLCHAIN}/llvm-ranlib"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="${TOOLCHAIN}/aarch64-linux-android33-clang"

# Ensure target is installed
rustup target add aarch64-linux-android

# Ensure git submodules are initialized
cd "${ROOT_DIR}"
git submodule update --init --recursive

# Block accidental upstream pushes on all submodules and apply local Android patches
for sub_dir in "${ROOT_DIR}"/native/*; do
    if [ -d "${sub_dir}/.git" ] || [ -f "${sub_dir}/.git" ]; then
        git -C "${sub_dir}" remote set-url --push origin no_push_allowed
    fi
done

PATCH_DIR="${SCRIPT_DIR}/patches"
for sub in proxmox proxmox-backup proxmox-fuse pxar; do
    PATCH_FILE="${PATCH_DIR}/${sub}.patch"
    SUB_PATH="${ROOT_DIR}/native/${sub}"
    if [ ! -f "${PATCH_FILE}" ]; then
        continue
    fi

    if git -C "${SUB_PATH}" apply --check "${PATCH_FILE}" 2>/dev/null; then
        echo "==> Applying Android patch to ${sub}..."
        git -C "${SUB_PATH}" apply "${PATCH_FILE}"
    elif git -C "${SUB_PATH}" apply --reverse --check "${PATCH_FILE}" 2>/dev/null; then
        echo "==> Android patch for ${sub} already applied."
    else
        echo "Error: Android patch for ${sub} does not apply cleanly." >&2
        echo "       Rebase it on the current upstream commit (see README) and try again." >&2
        exit 1
    fi
done

# Build native binary
cd "${ROOT_DIR}/native/proxmox-backup"
echo "==> Building proxmox-backup-client for aarch64-linux-android..."
cargo build --release --target aarch64-linux-android -p proxmox-backup-client --features openssl/vendored

# Copy and strip binary
DEST_DIR="${ROOT_DIR}/app/src/main/jniLibs/arm64-v8a"
mkdir -p "${DEST_DIR}"
SRC_BIN="${ROOT_DIR}/native/proxmox-backup/target/aarch64-linux-android/release/proxmox-backup-client"

echo "==> Stripping and copying binary to ${DEST_DIR}/libpbsclient.so..."
"${TOOLCHAIN}/llvm-strip" "${SRC_BIN}" -o "${DEST_DIR}/libpbsclient.so"
chmod +x "${DEST_DIR}/libpbsclient.so"

echo "==> Successfully built native binary:"
file "${DEST_DIR}/libpbsclient.so"
