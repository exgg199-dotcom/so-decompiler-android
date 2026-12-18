"""FastAPI backend coordinating ELF inspection, Ghidra headless, and angr jobs."""

from __future__ import annotations

import hmac
import json
import os
import re
import shutil
import threading
import time
import uuid
from concurrent.futures import ThreadPoolExecutor
from dataclasses import asdict, dataclass, field
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

from fastapi import Depends, FastAPI, File, Form, Header, HTTPException, Query, UploadFile
from fastapi.responses import FileResponse, Response

from worker.decompile import execute_job, get_ghidra_headless, is_angr_available

APP_VERSION = "0.2.0"
VALID_TOOLS = {"ghidra", "angr", "both", "elf_only"}
ALLOWED_ARTIFACTS = {
    "out_ghidra.c": "text/x-c",
    "out_ghidra.h": "text/x-chdr",
    "out_angr.c": "text/x-c",
    "log.txt": "text/plain; charset=utf-8",
    "metadata.json": "application/json",
}
_UUID_RE = re.compile(r"^[0-9a-f]{32}$")
_SAFE_NAME_RE = re.compile(r"[^A-Za-z0-9._-]")


def _utc_now() -> str:
    return datetime.now(timezone.utc).isoformat()


def _sanitize_filename(name: str | None) -> str:
    base = os.path.basename(name or "uploaded.so")
    cleaned = _SAFE_NAME_RE.sub("_", base).strip("._")
    return cleaned[:128] if cleaned else "uploaded.so"


@dataclass
class JobRecord:
    id: str
    filename: str
    file_size: int
    tool: str
    timeout: int
    angr_max_functions: int
    status: str = "queued"  # queued | running | completed | failed | cancelled
    phase: str = "queued"
    message: str = "Queued"
    error: str | None = None
    created_at: str = field(default_factory=_utc_now)
    started_at: str | None = None
    finished_at: str | None = None
    duration_sec: float | None = None
    artifacts: list[dict[str, Any]] = field(default_factory=list)


class JobManager:
    def __init__(self, data_dir: str, max_workers: int = 1) -> None:
        self.data_dir = Path(data_dir)
        self.data_dir.mkdir(parents=True, exist_ok=True)
        self._lock = threading.Lock()
        self._jobs: dict[str, JobRecord] = {}
        self._cancel_events: dict[str, threading.Event] = {}
        self._log_tails: dict[str, list[str]] = {}
        self._executor = ThreadPoolExecutor(max_workers=max_workers, thread_name_prefix="decompile")
        self._load_existing_jobs()

    def _job_dir(self, job_id: str) -> Path:
        if not _UUID_RE.match(job_id):
            raise HTTPException(status_code=400, detail="Invalid job ID")
        return self.data_dir / job_id

    def _persist(self, job: JobRecord) -> None:
        jdir = self.data_dir / job.id
        jdir.mkdir(parents=True, exist_ok=True)
        tmp = jdir / "job.json.tmp"
        final = jdir / "job.json"
        tmp.write_text(json.dumps(asdict(job), ensure_ascii=False, indent=2), encoding="utf-8")
        shutil.move(str(tmp), str(final))

    def _refresh_artifacts(self, job: JobRecord) -> None:
        out_dir = self.data_dir / job.id / "output"
        items: list[dict[str, Any]] = []
        if out_dir.is_dir():
            for name in ALLOWED_ARTIFACTS:
                p = out_dir / name
                if p.is_file():
                    items.append({"name": name, "size": p.stat().st_size})
        job.artifacts = items

    def _load_existing_jobs(self) -> None:
        for child in self.data_dir.iterdir():
            if not child.is_dir() or not _UUID_RE.match(child.name):
                continue
            meta_file = child / "job.json"
            if not meta_file.is_file():
                continue
            try:
                raw = json.loads(meta_file.read_text(encoding="utf-8"))
                job = JobRecord(**{k: raw[k] for k in JobRecord.__dataclass_fields__ if k in raw})
                if job.status in ("queued", "running"):
                    job.status = "failed"
                    job.phase = "failed"
                    job.error = "Server restarted before job completed"
                    job.message = "Interrupted by server restart"
                    job.finished_at = _utc_now()
                    self._persist(job)
                self._refresh_artifacts(job)
                self._jobs[job.id] = job
            except Exception:
                continue

    def create_and_submit(
        self,
        job_id: str,
        filename: str,
        file_size: int,
        input_path: Path,
        tool: str,
        timeout: int,
        angr_max_functions: int,
    ) -> JobRecord:
        job = JobRecord(
            id=job_id,
            filename=filename,
            file_size=file_size,
            tool=tool,
            timeout=timeout,
            angr_max_functions=angr_max_functions,
        )
        cancel_event = threading.Event()
        with self._lock:
            self._jobs[job_id] = job
            self._cancel_events[job_id] = cancel_event
            self._log_tails[job_id] = []
            self._persist(job)

        self._executor.submit(self._run_job, job_id, str(input_path))
        return job

    def _append_log(self, job_id: str, line: str) -> None:
        out_dir = self.data_dir / job_id / "output"
        out_dir.mkdir(parents=True, exist_ok=True)
        log_file = out_dir / "log.txt"
        stamp = datetime.now(timezone.utc).strftime("%H:%M:%S")
        entry = f"[{stamp}] {line}"
        with self._lock:
            tail = self._log_tails.setdefault(job_id, [])
            tail.append(entry)
            if len(tail) > 250:
                del tail[:-250]
            with open(log_file, "a", encoding="utf-8") as f:
                f.write(entry + "\n")

    def _set_phase(self, job_id: str, phase: str, message: str) -> None:
        with self._lock:
            job = self._jobs.get(job_id)
            if not job:
                return
            job.phase = phase
            job.message = message
            self._refresh_artifacts(job)
            self._persist(job)

    def _run_job(self, job_id: str, input_path: str) -> None:
        with self._lock:
            job = self._jobs.get(job_id)
            cancel_event = self._cancel_events.get(job_id, threading.Event())
            if not job:
                return
            if cancel_event.is_set():
                job.status = "cancelled"
                job.phase = "cancelled"
                job.message = "Cancelled before starting"
                job.finished_at = _utc_now()
                self._persist(job)
                return
            job.status = "running"
            job.started_at = _utc_now()
            self._persist(job)

        t0 = time.monotonic()
        output_dir = str(self.data_dir / job_id / "output")
        os.makedirs(output_dir, exist_ok=True)

        try:
            execute_job(
                input_file=input_path,
                output_dir=output_dir,
                tool=job.tool,
                timeout=job.timeout,
                angr_max_functions=job.angr_max_functions,
                log=lambda ln: self._append_log(job_id, ln),
                set_phase=lambda ph, msg: self._set_phase(job_id, ph, msg),
                cancel_event=cancel_event,
            )
            with self._lock:
                job.status = "completed"
                job.phase = "completed"
                job.message = "Completed"
                job.finished_at = _utc_now()
                job.duration_sec = round(time.monotonic() - t0, 2)
                self._refresh_artifacts(job)
                self._persist(job)
            self._append_log(job_id, f"[worker] Job completed in {job.duration_sec}s")
        except InterruptedError:
            with self._lock:
                job.status = "cancelled"
                job.phase = "cancelled"
                job.message = "Cancelled"
                job.error = "Cancelled by user"
                job.finished_at = _utc_now()
                job.duration_sec = round(time.monotonic() - t0, 2)
                self._refresh_artifacts(job)
                self._persist(job)
        except Exception as exc:
            self._append_log(job_id, f"[worker] ERROR: {exc}")
            with self._lock:
                job.status = "failed"
                job.phase = "failed"
                job.message = "Failed"
                job.error = str(exc)
                job.finished_at = _utc_now()
                job.duration_sec = round(time.monotonic() - t0, 2)
                self._refresh_artifacts(job)
                self._persist(job)
        finally:
            with self._lock:
                self._cancel_events.pop(job_id, None)

    def list_jobs(self) -> list[dict[str, Any]]:
        with self._lock:
            jobs = sorted(self._jobs.values(), key=lambda j: j.created_at, reverse=True)
            return [asdict(j) for j in jobs]

    def get_job(self, job_id: str) -> dict[str, Any]:
        if not _UUID_RE.match(job_id):
            raise HTTPException(status_code=400, detail="Invalid job ID")
        with self._lock:
            job = self._jobs.get(job_id)
            if not job:
                raise HTTPException(status_code=404, detail="Job not found")
            self._refresh_artifacts(job)
            data = asdict(job)
            data["log_tail"] = list(self._log_tails.get(job_id, []))
            return data

    def cancel_job(self, job_id: str) -> dict[str, Any]:
        if not _UUID_RE.match(job_id):
            raise HTTPException(status_code=400, detail="Invalid job ID")
        with self._lock:
            job = self._jobs.get(job_id)
            if not job:
                raise HTTPException(status_code=404, detail="Job not found")
            if job.status not in ("queued", "running"):
                return asdict(job)
            ev = self._cancel_events.get(job_id)
            if ev:
                ev.set()
            job.message = "Cancelling..."
            self._persist(job)
            return asdict(job)

    def delete_job(self, job_id: str) -> None:
        jdir = self._job_dir(job_id)
        with self._lock:
            job = self._jobs.get(job_id)
            if not job:
                raise HTTPException(status_code=404, detail="Job not found")
            if job.status in ("queued", "running"):
                ev = self._cancel_events.get(job_id)
                if ev:
                    ev.set()
                raise HTTPException(status_code=409, detail="Job is active; cancellation requested, retry deletion shortly.")
            self._jobs.pop(job_id, None)
            self._log_tails.pop(job_id, None)
        shutil.rmtree(jdir, ignore_errors=True)

    def get_artifact_path(self, job_id: str, name: str) -> Path:
        if name not in ALLOWED_ARTIFACTS:
            raise HTTPException(status_code=404, detail="Artifact not allowed or not found")
        jdir = self._job_dir(job_id)
        if not jdir.is_dir():
            raise HTTPException(status_code=404, detail="Job not found")
        path = jdir / "output" / name
        if not path.is_file():
            raise HTTPException(status_code=404, detail="Artifact not generated yet")
        return path

    def stats(self) -> dict[str, int]:
        with self._lock:
            queued = sum(1 for j in self._jobs.values() if j.status == "queued")
            running = sum(1 for j in self._jobs.values() if j.status == "running")
            total = len(self._jobs)
        return {"queued": queued, "running": running, "total": total}


def create_app(
    data_dir: str | None = None,
    api_key: str | None = None,
    max_workers: int | None = None,
    max_upload_mb: int | None = None,
    default_timeout: int | None = None,
) -> FastAPI:
    default_dir = str(Path(__file__).resolve().parent.parent / "data" / "jobs")
    resolved_data_dir = data_dir or os.getenv("DATA_DIR", default_dir)
    resolved_api_key = api_key if api_key is not None else os.getenv("API_KEY", "").strip()
    resolved_workers = max_workers or int(os.getenv("MAX_WORKERS", "1"))
    resolved_max_mb = max_upload_mb or int(os.getenv("MAX_UPLOAD_MB", "100"))
    resolved_timeout = default_timeout or int(os.getenv("DEFAULT_TIMEOUT", "600"))
    max_upload_bytes = resolved_max_mb * 1024 * 1024

    manager = JobManager(data_dir=resolved_data_dir, max_workers=resolved_workers)
    app = FastAPI(title="SO Decompiler Backend", version=APP_VERSION)
    app.state.manager = manager

    def verify_api_key(x_api_key: str | None = Header(default=None, alias="X-API-Key")) -> None:
        if not resolved_api_key:
            return
        if not x_api_key or not hmac.compare_digest(x_api_key, resolved_api_key):
            raise HTTPException(status_code=401, detail="Invalid or missing X-API-Key")

    @app.get("/api/health", dependencies=[Depends(verify_api_key)])
    def health() -> dict[str, Any]:
        return {
            "status": "ok",
            "version": APP_VERSION,
            "engines": {
                "elf_only": True,
                "ghidra": get_ghidra_headless() is not None,
                "angr": is_angr_available(),
            },
            "jobs": manager.stats(),
            "max_upload_mb": resolved_max_mb,
            "default_timeout": resolved_timeout,
        }

    @app.post("/api/jobs", status_code=202, dependencies=[Depends(verify_api_key)])
    async def create_job(
        file: UploadFile = File(...),
        tool: str = Form("ghidra"),
        timeout: int = Form(resolved_timeout),
        angr_max_functions: int = Form(200),
    ) -> dict[str, Any]:
        tool = tool.strip().lower()
        if tool not in VALID_TOOLS:
            raise HTTPException(status_code=400, detail=f"Invalid tool. Must be one of {sorted(VALID_TOOLS)}")
        if tool in ("ghidra", "both") and get_ghidra_headless() is None:
            raise HTTPException(status_code=503, detail="Ghidra engine is not available on this server")
        if tool in ("angr", "both") and not is_angr_available():
            raise HTTPException(status_code=503, detail="angr engine is not available on this server")

        timeout = max(15, min(timeout, 3600))
        angr_max_functions = max(0, min(angr_max_functions, 5000))

        job_id = uuid.uuid4().hex
        safe_name = _sanitize_filename(file.filename)
        upload_dir = manager.data_dir / job_id / "input"
        upload_dir.mkdir(parents=True, exist_ok=True)
        dest_path = upload_dir / safe_name

        total_bytes = 0
        try:
            with open(dest_path, "wb") as out:
                while True:
                    chunk = await file.read(1024 * 1024)
                    if not chunk:
                        break
                    total_bytes += len(chunk)
                    if total_bytes > max_upload_bytes:
                        raise HTTPException(
                            status_code=413,
                            detail=f"File exceeds maximum size of {resolved_max_mb} MB",
                        )
                    out.write(chunk)
        except Exception:
            shutil.rmtree(manager.data_dir / job_id, ignore_errors=True)
            raise
        finally:
            await file.close()

        if total_bytes == 0:
            shutil.rmtree(manager.data_dir / job_id, ignore_errors=True)
            raise HTTPException(status_code=400, detail="Uploaded file is empty")

        job = manager.create_and_submit(
            job_id=job_id,
            filename=safe_name,
            file_size=total_bytes,
            input_path=dest_path,
            tool=tool,
            timeout=timeout,
            angr_max_functions=angr_max_functions,
        )
        return asdict(job)

    @app.get("/api/jobs", dependencies=[Depends(verify_api_key)])
    def list_jobs() -> list[dict[str, Any]]:
        return manager.list_jobs()

    @app.get("/api/jobs/{job_id}", dependencies=[Depends(verify_api_key)])
    def get_job(job_id: str) -> dict[str, Any]:
        return manager.get_job(job_id)

    @app.post("/api/jobs/{job_id}/cancel", dependencies=[Depends(verify_api_key)])
    def cancel_job(job_id: str) -> dict[str, Any]:
        return manager.cancel_job(job_id)

    @app.delete("/api/jobs/{job_id}", status_code=204, dependencies=[Depends(verify_api_key)])
    def delete_job(job_id: str) -> Response:
        manager.delete_job(job_id)
        return Response(status_code=204)

    @app.get("/api/jobs/{job_id}/metadata", dependencies=[Depends(verify_api_key)])
    def get_metadata(job_id: str) -> Any:
        path = manager.get_artifact_path(job_id, "metadata.json")
        return json.loads(path.read_text(encoding="utf-8"))

    @app.get("/api/jobs/{job_id}/artifact/{name}", dependencies=[Depends(verify_api_key)])
    def download_artifact(job_id: str, name: str) -> FileResponse:
        path = manager.get_artifact_path(job_id, name)
        return FileResponse(path=str(path), media_type=ALLOWED_ARTIFACTS[name], filename=name)

    @app.get("/api/jobs/{job_id}/artifact/{name}/lines", dependencies=[Depends(verify_api_key)])
    def read_artifact_lines(
        job_id: str,
        name: str,
        start: int = Query(1, ge=1),
        count: int = Query(300, ge=1, le=2000),
    ) -> dict[str, Any]:
        path = manager.get_artifact_path(job_id, name)
        selected: list[str] = []
        total_lines = 0
        end_target = start + count - 1
        with open(path, "r", encoding="utf-8", errors="replace") as f:
            for idx, line in enumerate(f, start=1):
                total_lines = idx
                if start <= idx <= end_target:
                    selected.append(line.rstrip("\r\n"))

        end_line = start + len(selected) - 1 if selected else 0
        return {
            "name": name,
            "start_line": start,
            "end_line": end_line,
            "total_lines": total_lines,
            "content": "\n".join(selected),
        }

    @app.get("/api/jobs/{job_id}/artifact/{name}/search", dependencies=[Depends(verify_api_key)])
    def search_artifact(
        job_id: str,
        name: str,
        q: str = Query(..., min_length=1, max_length=200),
        limit: int = Query(100, ge=1, le=500),
    ) -> dict[str, Any]:
        path = manager.get_artifact_path(job_id, name)
        needle = q.lower()
        matches: list[dict[str, Any]] = []
        with open(path, "r", encoding="utf-8", errors="replace") as f:
            for idx, line in enumerate(f, start=1):
                if needle in line.lower():
                    matches.append({"line": idx, "text": line.rstrip("\r\n")[:300]})
                    if len(matches) >= limit:
                        break
        return {"name": name, "query": q, "matches": matches}

    return app


app = create_app()
