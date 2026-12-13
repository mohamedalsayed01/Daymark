"""Check the local install APK using the project's Android SDK and NDK."""

from __future__ import annotations

import argparse
import hashlib
import os
import re
import subprocess
import sys
import zipfile
from pathlib import Path

from prepare import STARTER, STARTER_SHA, checksum

MACHINES = {
    "armeabi-v7a": "ARM",
    "arm64-v8a": "AArch64",
    "x86_64": "Advanced Micro Devices X86-64",
    "x86": "Intel 80386",
}
PACKAGE = "dev.daymark.watch"
SYSTEM_LIBRARIES = {"libandroid.so", "liblog.so", "libc.so", "libdl.so", "libm.so"}


def verify_manifest(text: str) -> None:
    required = (
        f"package: name='{PACKAGE}'",
        "minSdkVersion:'30'",
        "targetSdkVersion:'36'",
        "uses-feature: name='android.hardware.type.watch'",
        f"launchable-activity: name='{PACKAGE}.MainActivity'",
    )
    for item in required:
        if item not in text:
            raise ValueError(f"Missing manifest entry {item}")
    if "application-debuggable" in text or "testOnly='true'" in text:
        raise ValueError("Expected an installable, non-debuggable APK")
    permissions = set(re.findall(r"uses-permission(?:-sdk-\d+)?: name='([^']+)'", text))
    expected = {"android.permission.INTERNET", "com.android.alarm.permission.SET_ALARM",
                PACKAGE + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"}
    if permissions != expected:
        raise ValueError(f"Unexpected permission changes: {sorted(permissions ^ expected)}")


def verify_application(tree: str) -> None:
    # aapt2 prints each element and its attributes before the next element.
    elements = re.split(r"(?m)^[ \t]*E: ", tree)
    app = next((s for s in elements if s.startswith("application ")), "")
    for key in ("allowBackup", "fullBackupContent", "usesCleartextTraffic"):
        if not re.search(rf"android:{key}\(0x[0-9a-f]+\)=false\b", app):
            raise ValueError(f"Expected android:{key} to be disabled")
    if re.search(r"android:(testOnly|debuggable)\(0x[0-9a-f]+\)=true\b", app):
        raise ValueError("Debug or test flag in the installable APK")
    if not any(s.startswith("meta-data ") and '"com.google.android.wearable.standalone"' in s
               and re.search(r"android:value\(0x[0-9a-f]+\)=true\b", s) for s in elements):
        raise ValueError("Missing standalone watch declaration")


def verify_elf(text: str, abi: str) -> None:
    machine = re.search(r"Machine:\s*([^\n]+)", text)
    if not machine or machine[1].strip() != MACHINES[abi]:
        raise ValueError(f"Incorrect machine for {abi}")
    loads = [row.split() for row in text.splitlines() if row.lstrip().startswith("LOAD ")]
    if not loads or any(int(row[-1], 16) < 16384 for row in loads):
        raise ValueError(f"{abi} has a segment below 16 KiB alignment")
    needed = set(re.findall(r"\(NEEDED\)\s+Shared library: \[([^\]]+)\]", text))
    if "libc.so" not in needed or not needed.issubset(SYSTEM_LIBRARIES):
        raise ValueError(f"Unexpected native dependencies for {abi}: {sorted(needed)}")
    exports = set(re.findall(r"\bFUNC\s+GLOBAL\s+DEFAULT\s+\d+\s+(\S+)", text))
    for name in ("create", "begin", "run", "cancel", "destroy"):
        if f"Java_dev_daymark_watch_NativeEngine_{name}" not in exports:
            raise ValueError(f"Missing JNI function {name} for {abi}")


def verify_native_paths(data: bytes, project: Path) -> None:
    normalized = data.replace(b"\\", b"/").lower()
    root = project.as_posix().encode("utf-8").lower().rstrip(b"/")
    if root + b"/" in normalized or re.search(rb"[a-z]:/users/[^/\0]+/", normalized):
        raise ValueError("Local build path in native library")


def check_assets(apk: zipfile.ZipFile) -> None:
    entries = apk.namelist()
    if len(entries) != len(set(entries)):
        raise ValueError("Duplicate APK entries")
    models = [name for name in entries if name.lower().endswith(".gguf")]
    if models != ["assets/" + STARTER]:
        raise ValueError("Expected exactly one bundled starter")
    info = apk.getinfo(models[0])
    if info.compress_type != zipfile.ZIP_STORED:
        raise ValueError("The starter asset is compressed")
    with apk.open(info) as model:
        if hashlib.file_digest(model, "sha256").hexdigest() != STARTER_SHA:
            raise ValueError("Packaged model checksum mismatch")
    for name in ("NOTICE.txt", "apache.txt", "llama.txt"):
        if not apk.read("assets/licenses/" + name).strip():
            raise ValueError(f"Empty notice {name}")


def verify(path: Path, sdk: Path, include_x86: bool) -> None:
    aapt = sdk / "build-tools/35.0.0/aapt2.exe"
    readelf = sdk / "ndk/28.2.13676358/toolchains/llvm/prebuilt/windows-x86_64/bin/llvm-readelf.exe"
    manifest = subprocess.check_output([aapt, "dump", "badging", path])
    verify_manifest(manifest.decode("utf-8"))
    tree = subprocess.check_output([aapt, "dump", "xmltree", path, "--file", "AndroidManifest.xml"])
    verify_application(tree.decode("utf-8"))
    abis = set(MACHINES)
    if not include_x86:
        abis.remove("x86")
    with zipfile.ZipFile(path) as apk:
        check_assets(apk)
        libraries = {n for n in apk.namelist() if n.endswith(".so")}
        if libraries != {f"lib/{abi}/libdaymark.so" for abi in abis}:
            raise ValueError(f"Unexpected native libraries: {sorted(libraries)}")
        for abi in sorted(abis):
            entry = apk.getinfo(f"lib/{abi}/libdaymark.so")
            if entry.compress_type != zipfile.ZIP_STORED:
                raise ValueError(f"Compressed library for {abi}")
            data = apk.read(entry)
            verify_native_paths(data, Path(__file__).resolve().parents[1])
            report = subprocess.check_output([readelf, "-hldW", "--dyn-syms", "-"], input=data)
            verify_elf(report.decode("utf-8"), abi)
    print("Verified manifest, starter, licenses, native paths and dependencies, JNI and 16 KiB ELF alignment")
    print(f"{path.name}  {path.stat().st_size} bytes  SHA-256 {checksum(path)}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--wear3-emulator", action="store_true", help="Also expect the x86 test ABI")
    args = parser.parse_args()
    try:
        verify(args.apk, Path(os.environ["ANDROID_HOME"]), args.wear3_emulator)
    except (OSError, KeyError, ValueError, zipfile.BadZipFile, subprocess.CalledProcessError) as error:
        sys.exit(f"APK check failed: {error}")
