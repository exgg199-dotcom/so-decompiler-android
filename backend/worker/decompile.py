"""Decompilation worker coordinating ELF inspection, Ghidra headless, and angr."""

from __future__ import annotations

import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import threading
from pathlib import Path
from typing import Any, Callable

from worker.elf_inspect import inspect_elf

BACKEND_ROOT = Path(__file__).resolve().parent.parent
SCRIPTS_DIR = BACKEND_ROOT / "scripts"
GHIDRA_SCRIPT = SCRIPTS_DIR / "Decompiler.java"

LogCallback = Callable[[str], None]
PhaseCallback = Callable[[str, str], None]

_GHIDRA_FN_DEF_RE = re.compile(r"^[A-Za-z_][\w\s\*]+?\b([A-Za-z_]\w*)\s*\(")


def get_ghidra_headless() -> str | None:
    ghidra_home = os.getenv("GHIDRA_HOME")
    if not ghidra_home:
        return None
    candidate = os.path.join(ghidra_home, "support", "analyzeHeadless")
    return candidate if os.path.isfile(candidate) else None


def is_angr_available() -> bool:
    try:
        import importlib.util

        return importlib.util.find_spec("angr") is not None
    except Exception:
        return False


def _run_subprocess(
    cmd: list[str],
    timeout: int,
    log: LogCallback,
    cancel_event: threading.Event,
    cwd: str | None = None,
) -> int:
    proc = subprocess.Popen(
        cmd,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        bufsize=1,
        cwd=cwd,
    )

    output_lines: list[str] = []

    def _reader() -> None:
        assert proc.stdout is not None
        for line in proc.stdout:
            clean = line.rstrip("\r\n")
            if clean:
                output_lines.append(clean)
                log(clean)

    reader_thread = threading.Thread(target=_reader, daemon=True)
    reader_thread.start()

    elapsed = 0.0
    step = 0.25
    while proc.poll() is None:
        if cancel_event.is_set():
            log("[worker] Cancellation requested — terminating subprocess...")
            proc.terminate()
            try:
                proc.wait(timeout=5)
            except subprocess.TimeoutExpired:
                proc.kill()
            reader_thread.join(timeout=2)
            raise InterruptedError("Job cancelled by user")

        if elapsed >= timeout:
            log(f"[worker] Timeout ({timeout}s) exceeded — terminating subprocess...")
            proc.terminate()
            try:
                proc.wait(timeout=5)
            except subprocess.TimeoutExpired:
                proc.kill()
            reader_thread.join(timeout=2)
            raise TimeoutError(f"Decompiler timed out after {timeout} seconds")

        try:
            proc.wait(timeout=step)
        except subprocess.TimeoutExpired:
            elapsed += step

    reader_thread.join(timeout=5)
    return int(proc.returncode or 0)


def _index_ghidra_c_lines(c_path: str, functions: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """Attach approximate 1-based line numbers in out_ghidra.c to each Ghidra function."""
    if not os.path.isfile(c_path) or not functions:
        return functions

    first_line_by_name: dict[str, int] = {}
    with open(c_path, "r", encoding="utf-8", errors="replace") as f:
        for lineno, line in enumerate(f, start=1):
            if not line or line[0].isspace() or line.startswith(("//", "/*", "*", "#")):
                continue
            m = _GHIDRA_FN_DEF_RE.match(line)
            if m:
                name = m.group(1)
                first_line_by_name.setdefault(name, lineno)

    for fn in functions:
        name = fn.get("name", "")
        sanitized = re.sub(r"[^A-Za-z0-9_]", "_", name)
        fn["line"] = first_line_by_name.get(name) or first_line_by_name.get(sanitized) or 0

    return functions


def run_ghidra(
    input_file: str,
    output_dir: str,
    timeout: int,
    log: LogCallback,
    cancel_event: threading.Event,
) -> list[dict[str, Any]]:
    headless = get_ghidra_headless()
    if not headless:
        raise RuntimeError("Ghidra is not configured (GHIDRA_HOME/support/analyzeHeadless missing).")
    if not GHIDRA_SCRIPT.is_file():
        raise RuntimeError(f"Ghidra script missing: {GHIDRA_SCRIPT}")

    out_c = os.path.join(output_dir, "out_ghidra.c")
    fn_json = os.path.join(output_dir, "ghidra_functions.json")

    with tempfile.TemporaryDirectory(prefix="ghidra_proj_") as project_dir:
        cmd = [
            headless,
            project_dir,
            "so_project",
            "-import",
            input_file,
            "-scriptPath",
            str(SCRIPTS_DIR),
            "-postScript",
            "Decompiler.java",
            out_c,
            fn_json,
            "-deleteProject",
        ]
        log(f"[ghidra] Starting headless analysis on {os.path.basename(input_file)}")
        rc = _run_subprocess(cmd, timeout=timeout, log=log, cancel_event=cancel_event)
        log(f"[ghidra] Process exited with code {rc}")

        if rc != 0 and not os.path.isfile(out_c):
            raise RuntimeError(f"Ghidra analyzeHeadless failed (exit {rc})")
        if not os.path.isfile(out_c):
            raise RuntimeError("Ghidra finished without producing out_ghidra.c")

    functions: list[dict[str, Any]] = []
    if os.path.isfile(fn_json):
        with open(fn_json, "r", encoding="utf-8") as jf:
            functions = json.load(jf)
        os.remove(fn_json)
        functions = _index_ghidra_c_lines(out_c, functions)

    return functions


def run_angr(
    input_file: str,
    output_dir: str,
    timeout: int,
    max_functions: int,
    log: LogCallback,
    cancel_event: threading.Event,
) -> list[dict[str, Any]]:
    if not is_angr_available():
        raise RuntimeError("angr is not installed in this environment.")

    out_c = os.path.join(output_dir, "out_angr.c")
    fn_json = os.path.join(output_dir, "angr_functions.json")

    cmd = [
        sys.executable,
        "-m",
        "worker.angr_runner",
        input_file,
        out_c,
        fn_json,
        "--max-functions",
        str(max_functions),
    ]
    rc = _run_subprocess(
        cmd,
        timeout=timeout,
        log=log,
        cancel_event=cancel_event,
        cwd=str(BACKEND_ROOT),
    )
    if rc != 0 and not os.path.isfile(out_c):
        raise RuntimeError(f"angr runner failed (exit {rc})")
    if not os.path.isfile(out_c):
        raise RuntimeError("angr finished without producing out_angr.c")

    functions: list[dict[str, Any]] = []
    if os.path.isfile(fn_json):
        with open(fn_json, "r", encoding="utf-8") as jf:
            functions = json.load(jf)
        os.remove(fn_json)

    return functions


def _save_metadata(output_dir: str, metadata: dict[str, Any]) -> None:
    tmp_path = os.path.join(output_dir, "metadata.json.tmp")
    final_path = os.path.join(output_dir, "metadata.json")
    with open(tmp_path, "w", encoding="utf-8") as f:
        json.dump(metadata, f, ensure_ascii=False)
    shutil.move(tmp_path, final_path)


def execute_job(
    input_file: str,
    output_dir: str,
    tool: str,
    timeout: int,
    angr_max_functions: int,
    log: LogCallback,
    set_phase: PhaseCallback,
    cancel_event: threading.Event,
) -> dict[str, Any]:
    """Run ELF inspection followed by the selected decompiler engine(s)."""
    os.makedirs(output_dir, exist_ok=True)

    set_phase("inspecting", "Inspecting ELF headers, symbols, and strings...")
    log(f"[worker] Inspecting ELF: {os.path.basename(input_file)}")
    metadata = inspect_elf(input_file)
    _save_metadata(output_dir, metadata)

    if not metadata.get("is_elf"):
        raise ValueError(metadata.get("error", "Uploaded file is not a valid ELF binary."))

    log(
        f"[worker] ELF {metadata['arch']} {metadata['bits']}-bit {metadata['endian']} | "
        f"exports={len(metadata['exports'])} imports={len(metadata['imports'])} "
        f"deps={len(metadata['dependencies'])} strings={len(metadata['strings'])}"
    )

    if cancel_event.is_set():
        raise InterruptedError("Job cancelled by user")

    if tool == "elf_only":
        return metadata

    if tool in ("ghidra", "both"):
        set_phase("ghidra", "Running Ghidra headless decompiler...")
        ghidra_fns = run_ghidra(input_file, output_dir, timeout, log, cancel_event)
        metadata["ghidra_functions"] = ghidra_fns
        _save_metadata(output_dir, metadata)
        log(f"[worker] Ghidra indexed {len(ghidra_fns)} functions.")

    if tool in ("angr", "both"):
        set_phase("angr", "Running angr decompiler...")
        angr_fns = run_angr(input_file, output_dir, timeout, angr_max_functions, log, cancel_event)
        metadata["angr_functions"] = angr_fns
        _save_metadata(output_dir, metadata)
        log(f"[worker] angr indexed {len(angr_fns)} functions.")

    return metadata
