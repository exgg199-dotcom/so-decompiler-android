"""One-shot CLI runner for containerized / GitHub Actions decompilation jobs."""

from __future__ import annotations

import argparse
import json
import os
import shutil
import threading
import time
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

from worker.decompile import execute_job

ALLOWED_OUTPUTS = ("out_ghidra.c", "out_ghidra.h", "out_angr.c", "log.txt", "metadata.json")


def _utc_now() -> str:
    return datetime.now(timezone.utc).isoformat()


def _collect_artifacts(output_dir: Path) -> list[dict[str, Any]]:
    items: list[dict[str, Any]] = []
    for name in ALLOWED_OUTPUTS:
        p = output_dir / name
        if p.is_file():
            items.append({"name": name, "size": p.stat().st_size})
    return items


def _write_json_atomic(path: Path, data: dict[str, Any]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(path.suffix + ".tmp")
    tmp.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")
    shutil.move(str(tmp), str(path))


def main() -> int:
    parser = argparse.ArgumentParser(description="Run a single SO Decompiler job.")
    parser.add_argument("--input", required=True, help="Path to input .so file")
    parser.add_argument("--output", required=True, help="Directory for output artifacts")
    parser.add_argument("--tool", default="ghidra", choices=["ghidra", "angr", "both", "elf_only"])
    parser.add_argument("--timeout", type=int, default=600)
    parser.add_argument("--angr-max-functions", type=int, default=200)
    parser.add_argument("--status-file", default="", help="Optional path to write JSON status summary")
    args = parser.parse_args()

    out_dir = Path(args.output)
    out_dir.mkdir(parents=True, exist_ok=True)
    log_path = out_dir / "log.txt"
    status_path = Path(args.status_file) if args.status_file else None

    log_tail: list[str] = []
    started_at = _utc_now()
    t0 = time.monotonic()

    state: dict[str, Any] = {
        "status": "running",
        "phase": "starting",
        "message": "Starting worker...",
        "error": None,
        "started_at": started_at,
        "finished_at": None,
        "duration_sec": None,
        "artifacts": [],
        "log_tail": [],
    }

    def save_status() -> None:
        if status_path is not None:
            state["artifacts"] = _collect_artifacts(out_dir)
            state["log_tail"] = list(log_tail[-120:])
            _write_json_atomic(status_path, state)

    def log(line: str) -> None:
        stamp = datetime.now(timezone.utc).strftime("%H:%M:%S")
        entry = f"[{stamp}] {line}"
        print(entry, flush=True)
        log_tail.append(entry)
        if len(log_tail) > 250:
            del log_tail[:-250]
        with open(log_path, "a", encoding="utf-8") as lf:
            lf.write(entry + "\n")

    def set_phase(phase: str, message: str) -> None:
        state["phase"] = phase
        state["message"] = message
        save_status()

    save_status()

    try:
        execute_job(
            input_file=os.path.abspath(args.input),
            output_dir=str(out_dir),
            tool=args.tool,
            timeout=max(15, min(args.timeout, 3600)),
            angr_max_functions=max(0, min(args.angr_max_functions, 5000)),
            log=log,
            set_phase=set_phase,
            cancel_event=threading.Event(),
        )
        duration = round(time.monotonic() - t0, 2)
        log(f"[worker] Job completed in {duration}s")
        state["status"] = "completed"
        state["phase"] = "completed"
        state["message"] = "Completed"
        state["finished_at"] = _utc_now()
        state["duration_sec"] = duration
        save_status()
        return 0
    except Exception as exc:
        duration = round(time.monotonic() - t0, 2)
        log(f"[worker] ERROR: {exc}")
        state["status"] = "failed"
        state["phase"] = "failed"
        state["message"] = "Failed"
        state["error"] = str(exc)
        state["finished_at"] = _utc_now()
        state["duration_sec"] = duration
        save_status()
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
