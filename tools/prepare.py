"""Prepare checksum-pinned build inputs with Python 3.11 or newer."""

from __future__ import annotations

import argparse
import hashlib
import shutil
import sys
import tempfile
import urllib.request
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DEPS = ROOT / ".deps"
# Both fixed inputs are below this ceiling, even if the response has no Content-Length.
MAX_INPUT_BYTES = 128 * 1024 * 1024
REVISION = "60130d18f9ac7f42cb4d7f6060b088a45d8f242e"
ENGINE_SHA = "d7a8bca9d41176457db5c3b924b8928d53c039dd777807ab337eda75b98c56e7"
ENGINE_URL = f"https://codeload.github.com/ggml-org/llama.cpp/zip/{REVISION}"
STARTER = "SmolLM2-135M-Instruct-Q4_K_M.gguf"
STARTER_SHA = "2e8040ceae7815abe0dcb3540b9995eaa1fa0d2ca9e797d0a635ae4433c68c2d"
STARTER_URL = (
    "https://huggingface.co/bartowski/SmolLM2-135M-Instruct-GGUF/resolve/"
    f"09816acd5d99df7be770d85ea30822623dab342c/{STARTER}"
)


def checksum(path: Path) -> str:
    with path.open("rb") as source:
        return hashlib.file_digest(source, "sha256").hexdigest()


def fetch(url: str, output: Path, expected: str, cache: Path | None, offline: bool) -> None:
    cached = cache / output.name if cache else None
    print(f"Preparing {output.name}", flush=True)
    from_cache = cached is not None and cached.is_file()
    if cached is not None and from_cache:
        if cached.stat().st_size > MAX_INPUT_BYTES:
            raise ValueError(f"Cached input too large: {output.name}")
        shutil.copyfile(cached, output)
    elif offline:
        raise FileNotFoundError(f"Offline build needs a cached copy of {output.name}.")
    else:
        with urllib.request.urlopen(url, timeout=90) as response, output.open("xb") as stream:
            if not response.geturl().startswith("https://"):
                raise ValueError("Insecure download redirect")
            while block := response.read(1024 * 1024):
                if stream.tell() + len(block) > MAX_INPUT_BYTES:
                    raise ValueError(f"Download too large: {output.name}")
                stream.write(block)
    if checksum(output) != expected:
        raise ValueError(f"SHA-256 mismatch for {output.name}. Check the cache or download.")
    if cached is not None and not from_cache:
        # A later clean offline build can recover even after .deps is discarded.
        cached.parent.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=cached.parent) as temp:
            staged = Path(temp) / output.name
            shutil.copyfile(output, staged)
            staged.replace(cached)


def unpack_engine(archive: Path, stage: Path) -> None:
    folder = stage / f"llama.cpp-{REVISION}"
    with zipfile.ZipFile(archive) as bundle:
        for member in bundle.infolist():
            path = stage / member.filename
            if not path.resolve().is_relative_to(folder.resolve()):
                raise ValueError(f"Unexpected archive path: {member.filename}")
        bundle.extractall(stage)
    if not (folder / "include/llama.h").is_file() or not (folder / "CMakeLists.txt").is_file():
        raise ValueError("Incomplete engine source archive")
    # The ZIP lacks .git. Avoid reporting a parent repository's HEAD as the engine revision.
    info = folder / "cmake/build-info.cmake"
    original = info.read_text(encoding="utf-8")
    if original.count("if(Git_FOUND)") != 1:
        raise ValueError("Unexpected upstream build metadata script")
    info.write_text(
        original.replace("if(Git_FOUND)", "if(Git_FOUND AND NOT DEFINED LLAMA_BUILD_COMMIT)"),
        encoding="utf-8",
    )
    (folder / ".daymark-revision").write_text(REVISION, encoding="ascii")
    folder.rename(DEPS / "llama.cpp")


def prepare(cache: Path | None, offline: bool = False) -> None:
    DEPS.mkdir(exist_ok=True)
    engine = DEPS / "llama.cpp"
    marker = engine / ".daymark-revision"
    model = DEPS / "assets" / STARTER
    with tempfile.TemporaryDirectory(dir=DEPS) as temp:
        stage = Path(temp)
        if not engine.exists():
            archive = stage / "llama.zip"
            fetch(ENGINE_URL, archive, ENGINE_SHA, cache, offline)
            unpack_engine(archive, stage)
        elif (not marker.is_file() or marker.read_text(encoding="ascii") != REVISION
              or not (engine / "include/llama.h").is_file()
              or not (engine / "CMakeLists.txt").is_file()):
            raise ValueError("Move the stale .deps/llama.cpp directory aside and run again.")
        if not model.is_file() or checksum(model) != STARTER_SHA:
            staged = stage / STARTER
            fetch(STARTER_URL, staged, STARTER_SHA, cache, offline)
            model.parent.mkdir(exist_ok=True)
            staged.replace(model)
    print(f"Ready: llama.cpp {REVISION[:12]} and {STARTER}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cache", type=Path, help="Reuse or store verified build downloads here.")
    parser.add_argument("--offline", action="store_true", help="Forbid network requests.")
    options = parser.parse_args()
    try:
        prepare(options.cache, options.offline)
    except (OSError, ValueError, zipfile.BadZipFile) as error:
        sys.exit(f"Preparation failed: {error}")
