"""Exercise installation with tiny local fixtures and no network access."""

import contextlib
import hashlib
import io
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest.mock import patch
from urllib.response import addinfourl

import prepare


class PreparationTest(unittest.TestCase):
    def setUp(self) -> None:
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        root = Path(tmp.name)
        self.cache = root / "cache"
        self.cache.mkdir()
        self.deps = root / ".deps"
        self.archive = self.cache / "llama.zip"
        self.starter = self.cache / prepare.STARTER
        self.starter.write_bytes(b"GGUFtest")
        self.folder = f"llama.cpp-{prepare.REVISION}"
        with zipfile.ZipFile(self.archive, "w") as archive:
            archive.writestr(f"{self.folder}/include/llama.h", "// public API")
            archive.writestr(f"{self.folder}/CMakeLists.txt", "# project")
            archive.writestr(f"{self.folder}/cmake/build-info.cmake", "if(Git_FOUND)\nendif()")
        self.enterContext(patch.multiple(
            prepare, DEPS=self.deps, ENGINE_SHA=prepare.checksum(self.archive),
            STARTER_SHA=hashlib.sha256(b"GGUFtest").hexdigest(),
        ))
        self.enterContext(contextlib.redirect_stdout(io.StringIO()))
        self.network = self.enterContext(patch("urllib.request.urlopen",
                                                side_effect=AssertionError("Network access")))

    def test_cached_inputs_are_idempotent_even_without_the_cache(self) -> None:
        prepare.prepare(self.cache, offline=True)
        engine = self.deps / "llama.cpp"
        self.assertEqual((engine / ".daymark-revision").read_text(), prepare.REVISION)
        self.assertIn("NOT DEFINED LLAMA_BUILD_COMMIT", (engine / "cmake/build-info.cmake").read_text())
        (self.cache / "llama.zip").unlink()
        self.starter.unlink()
        prepare.prepare(None, offline=True)
        self.assertEqual((self.deps / "assets" / prepare.STARTER).read_bytes(), b"GGUFtest")
        self.network.assert_not_called()

    def test_first_download_primes_a_fresh_offline_build(self) -> None:
        fresh = self.deps.parent / "downloads"
        self.network.side_effect = [
            addinfourl(io.BytesIO(self.archive.read_bytes()), {}, prepare.ENGINE_URL),
            addinfourl(io.BytesIO(self.starter.read_bytes()), {}, prepare.STARTER_URL),
        ]
        prepare.prepare(fresh)
        self.assertEqual((fresh / "llama.zip").read_bytes(), self.archive.read_bytes())
        self.assertEqual((fresh / prepare.STARTER).read_bytes(), self.starter.read_bytes())
        self.deps.rename(self.deps.parent / "first-build")
        prepare.prepare(fresh, offline=True)
        self.assertEqual(self.network.call_count, 2)
        self.assertEqual((self.deps / "assets" / prepare.STARTER).read_bytes(), b"GGUFtest")

    def test_failed_downloads_never_poison_the_cache(self) -> None:
        fresh = self.deps.parent / "downloads"
        for url, data, error in [
            ("http://example.invalid/file", b"abc", "Insecure"),
            (prepare.ENGINE_URL, b"wrong", "mismatch"),
            (prepare.ENGINE_URL, b"x" * 33, "too large"),
        ]:
            with self.subTest(error=error), patch.object(prepare, "MAX_INPUT_BYTES", 32):
                self.network.side_effect = [addinfourl(io.BytesIO(data), {}, url)]
                with self.assertRaisesRegex(ValueError, error):
                    prepare.prepare(fresh)
                self.assertFalse((fresh / "llama.zip").exists())
                self.assertEqual(list(self.deps.iterdir()), [])

    def test_rejects_an_oversized_local_input_before_copying(self) -> None:
        with patch.object(prepare, "MAX_INPUT_BYTES", 8):
            with self.assertRaisesRegex(ValueError, "Cached input too large"):
                prepare.prepare(self.cache)
        self.assertEqual(list(self.deps.iterdir()), [])
        self.network.assert_not_called()

    def test_cached_download_hash_failure_keeps_previous_model(self) -> None:
        prepare.prepare(self.cache, offline=True)
        target = self.deps / "assets" / prepare.STARTER
        target.write_bytes(b"previous")
        self.starter.write_bytes(b"GGUFfake")
        with self.assertRaisesRegex(ValueError, "SHA-256 mismatch"):
            prepare.prepare(self.cache, offline=True)
        self.assertEqual(target.read_bytes(), b"previous")
        self.assertEqual({p.name for p in self.deps.iterdir()}, {"assets", "llama.cpp"})
        self.starter.write_bytes(b"GGUFtest")
        prepare.prepare(self.cache, offline=True)
        self.assertEqual(target.read_bytes(), b"GGUFtest")

    def test_missing_inputs_in_offline_mode_do_not_fetch(self) -> None:
        with self.assertRaisesRegex(FileNotFoundError, "llama.zip"):
            prepare.prepare(None, offline=True)
        self.assertEqual(list(self.deps.iterdir()), [])
        self.network.assert_not_called()

    def test_stale_checkout_is_preserved(self) -> None:
        prepare.prepare(self.cache)
        marker = self.deps / "llama.cpp/.daymark-revision"
        marker.write_text("different", encoding="ascii")
        with self.assertRaisesRegex(ValueError, "stale"):
            prepare.prepare(self.cache)
        self.assertEqual(marker.read_text(), "different")

    def test_archive_cannot_escape_staging_even_with_a_matching_hash(self) -> None:
        with zipfile.ZipFile(self.archive, "a") as archive:
            archive.writestr(f"{self.folder}/../../escape", "outside")
        with patch.object(prepare, "ENGINE_SHA", prepare.checksum(self.archive)):
            with self.assertRaisesRegex(ValueError, "Unexpected archive path"):
                prepare.prepare(self.cache, offline=True)
        self.assertEqual(list(self.deps.iterdir()), [])

    def test_missing_source_and_changed_build_metadata_fail_closed(self) -> None:
        for metadata, expected in [(False, "Incomplete"), (True, "Unexpected upstream")]:
            with self.subTest(metadata=metadata):
                with zipfile.ZipFile(self.archive, "w") as archive:
                    archive.writestr(f"{self.folder}/CMakeLists.txt", "# project")
                    if metadata:
                        archive.writestr(f"{self.folder}/include/llama.h", "// public API")
                        archive.writestr(f"{self.folder}/cmake/build-info.cmake", "# changed")
                with patch.object(prepare, "ENGINE_SHA", prepare.checksum(self.archive)):
                    with self.assertRaisesRegex(ValueError, expected):
                        prepare.prepare(self.cache, offline=True)
                self.assertEqual(list(self.deps.iterdir()), [])
