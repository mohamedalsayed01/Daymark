import hashlib
import io
import unittest
import zipfile
from pathlib import Path
from unittest.mock import patch

import check_apk


class PackageTest(unittest.TestCase):
    def test_rejects_debug_permissions_and_missing_launcher(self) -> None:
        manifest = """package: name='dev.daymark.watch'
minSdkVersion:'30'
targetSdkVersion:'36'
launchable-activity: name='dev.daymark.watch.MainActivity'
uses-feature: name='android.hardware.type.watch'
uses-permission: name='android.permission.INTERNET'
uses-permission: name='com.android.alarm.permission.SET_ALARM'
uses-permission: name='dev.daymark.watch.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'
"""
        check_apk.verify_manifest(manifest)
        for invalid in (manifest + "application-debuggable",
                        manifest.replace("MainActivity", "Missing"),
                        manifest + "uses-permission: name='android.permission.RECORD_AUDIO'",
                        manifest + "uses-permission-sdk-23: name='android.permission.CAMERA'"):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                check_apk.verify_manifest(invalid)

    def test_installable_app_has_standalone_and_private_defaults(self) -> None:
        tree = """E: application (line=2)
  A: android:allowBackup(0x01010280)=false
  A: android:fullBackupContent(0x010104eb)=false
  A: android:usesCleartextTraffic(0x010104ec)=false
  E: meta-data (line=3)
    A: android:name(0x01010003)="com.google.android.wearable.standalone"
    A: android:value(0x01010024)=true
"""
        check_apk.verify_application(tree)
        for invalid in (tree.replace("false", "true", 1), tree.replace("true", "false"),
                        tree.replace("standalone", "other"), tree.replace("fullBackupContent", "other"),
                        tree.replace("usesCleartextTraffic", "other"),
                        tree.replace("  E:", "  A: android:testOnly(0x1234)=true\n  E:"),
                        tree.replace("  E:", "  A: android:debuggable(0x1234)=true\n  E:")):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                check_apk.verify_application(invalid)

    def test_requires_correct_machine_symbols_and_alignment_for_every_segment(self) -> None:
        exports = ["FUNC GLOBAL DEFAULT 14 Java_dev_daymark_watch_NativeEngine_" + name
                   for name in ("cancel", "begin", "run", "create", "destroy")]
        report = "\n".join(["Machine: ARM", " LOAD 0x0 0x4000", " LOAD 0x10 0x4000",
                            "(NEEDED) Shared library: [libc.so]"] + exports)
        check_apk.verify_elf(report, "armeabi-v7a")
        for invalid in (report.replace("0x4000", "0x1000", 1), report.replace("ARM", "AArch64"),
                        report.replace("LOAD", "OTHER"), report.replace("cancel", "missing"),
                        report.replace("cancel", "cancelExtra"), report.replace("14", "UND", 1),
                        report.replace("(NEEDED)", "(OTHER)"),
                        report + "\n(NEEDED) Shared library: [libOpenCL.so]"):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                check_apk.verify_elf(invalid, "armeabi-v7a")

    def test_release_diagnostics_must_omit_host_paths(self) -> None:
        project = Path("X:/dev/daymark")
        check_apk.verify_native_paths(b"\0./.deps/llama.cpp/src/model.cpp\0", project)
        for leaked in (b"X:/dev/Daymark/src/x.cpp", rb"X:\Dev\Daymark\src\x.cpp",
                       b"D:/Users/example/other-build/llama.cpp"):
            with self.subTest(leaked=leaked), self.assertRaisesRegex(ValueError, "Local build path"):
                check_apk.verify_native_paths(b"\0" + leaked + b"\0", project)

    def test_only_the_pinned_starter_may_be_bundled(self) -> None:
        data = b"GGUFtest"
        with patch.object(check_apk, "STARTER_SHA", hashlib.sha256(data).hexdigest()):
            for variant in ("good", "corrupt", "compressed", "extra", "empty_notice"):
                with self.subTest(variant=variant), zipfile.ZipFile(io.BytesIO(), "w") as archive:
                    archive.writestr("assets/" + check_apk.STARTER,
                                     data if variant != "corrupt" else b"GGUFfake",
                                     zipfile.ZIP_DEFLATED if variant == "compressed" else zipfile.ZIP_STORED)
                    if variant == "extra":
                        archive.writestr("assets/extra.gguf", data)
                    for name in ("NOTICE.txt", "llama.txt", "apache.txt"):
                        archive.writestr("assets/licenses/" + name,
                                         "" if variant == "empty_notice" else "notice")
                    if variant == "good":
                        check_apk.check_assets(archive)
                    else:
                        with self.assertRaises(ValueError):
                            check_apk.check_assets(archive)
