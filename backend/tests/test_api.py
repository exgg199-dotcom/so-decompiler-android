"""Unit and API tests for the SO Decompiler backend."""

from __future__ import annotations

import struct
import sys
import time
from pathlib import Path

from fastapi.testclient import TestClient

BACKEND_DIR = Path(__file__).resolve().parent.parent
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

from app.main import create_app


def _minimal_elf64_aarch64() -> bytes:
    """Build a minimal valid 64-bit little-endian AArch64 ELF shared object header."""
    e_ident = bytearray(16)
    e_ident[0:4] = b"\x7fELF"
    e_ident[4] = 2  # ELFCLASS64
    e_ident[5] = 1  # ELFDATA2LSB
    e_ident[6] = 1  # EV_CURRENT
    e_ident[7] = 0  # ELFOSABI_NONE
    header = struct.pack(
        "<HHIQQQIHHHHHH",
        3,       # ET_DYN
        183,     # EM_AARCH64
        1,       # EV_CURRENT
        0x1000,  # e_entry
        0,       # e_phoff
        0,       # e_shoff
        0,       # e_flags
        64,      # e_ehsize
        56,      # e_phentsize
        0,       # e_phnum
        64,      # e_shentsize
        0,       # e_shnum
        0,       # e_shstrndx
    )
    return bytes(e_ident) + header + b"\x00HelloFromMinimalElf\x00"


def _wait_job(client: TestClient, job_id: str, headers: dict[str, str] | None = None, timeout: float = 5.0) -> dict:
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        resp = client.get(f"/api/jobs/{job_id}", headers=headers)
        assert resp.status_code == 200
        data = resp.json()
        if data["status"] in ("completed", "failed", "cancelled"):
            return data
        time.sleep(0.05)
    raise AssertionError("Job did not finish in time")


def test_health_and_api_key(tmp_path: Path) -> None:
    app = create_app(data_dir=str(tmp_path), api_key="secret123")
    client = TestClient(app)

    assert client.get("/api/health").status_code == 401
    assert client.get("/api/health", headers={"X-API-Key": "wrong"}).status_code == 401

    resp = client.get("/api/health", headers={"X-API-Key": "secret123"})
    assert resp.status_code == 200
    body = resp.json()
    assert body["status"] == "ok"
    assert body["engines"]["elf_only"] is True


def test_elf_only_job_lifecycle_and_artifact_endpoints(tmp_path: Path) -> None:
    app = create_app(data_dir=str(tmp_path), api_key="")
    client = TestClient(app)

    elf_bytes = _minimal_elf64_aarch64()
    resp = client.post(
        "/api/jobs",
        files={"file": ("../../evil/libdemo.so", elf_bytes, "application/octet-stream")},
        data={"tool": "elf_only"},
    )
    assert resp.status_code == 202
    job = resp.json()
    assert job["filename"] == "libdemo.so"
    job_id = job["id"]

    done = _wait_job(client, job_id)
    assert done["status"] == "completed", done
    artifact_names = {a["name"] for a in done["artifacts"]}
    assert "metadata.json" in artifact_names
    assert "log.txt" in artifact_names

    meta = client.get(f"/api/jobs/{job_id}/metadata").json()
    assert meta["is_elf"] is True
    assert meta["arch"] == "AArch64"
    assert meta["bits"] == 64
    assert meta["endian"] == "little"
    assert meta["entry_point"] == "0x1000"
    assert "HelloFromMinimalElf" in meta["strings"]

    # Pagination & search on log.txt
    lines = client.get(f"/api/jobs/{job_id}/artifact/log.txt/lines?start=1&count=2").json()
    assert lines["start_line"] == 1
    assert lines["total_lines"] >= 2

    search = client.get(f"/api/jobs/{job_id}/artifact/log.txt/search?q=AArch64").json()
    assert len(search["matches"]) >= 1

    # Disallowed artifact names & traversal rejected
    assert client.get(f"/api/jobs/{job_id}/artifact/job.json").status_code == 404
    assert client.get("/api/jobs/not-a-uuid").status_code == 400

    # Delete job
    assert client.delete(f"/api/jobs/{job_id}").status_code == 204
    assert client.get(f"/api/jobs/{job_id}").status_code == 404


def test_invalid_file_and_size_limit(tmp_path: Path) -> None:
    app = create_app(data_dir=str(tmp_path), api_key="", max_upload_mb=1)
    client = TestClient(app)

    # Empty file rejected
    r_empty = client.post("/api/jobs", files={"file": ("a.so", b"")}, data={"tool": "elf_only"})
    assert r_empty.status_code == 400

    # Non-ELF fails cleanly
    r_bad = client.post("/api/jobs", files={"file": ("notelf.so", b"plain text")}, data={"tool": "elf_only"})
    assert r_bad.status_code == 202
    done = _wait_job(client, r_bad.json()["id"])
    assert done["status"] == "failed"
    assert "ELF" in (done["error"] or "")

    # Oversized file rejected
    r_big = client.post(
        "/api/jobs",
        files={"file": ("big.so", b"x" * (1024 * 1024 + 10))},
        data={"tool": "elf_only"},
    )
    assert r_big.status_code == 413


def test_worker_cli_elf_only(tmp_path: Path) -> None:
    import json
    import subprocess

    in_so = tmp_path / "sample.so"
    in_so.write_bytes(_minimal_elf64_aarch64())
    out_dir = tmp_path / "out"
    status_file = tmp_path / "status.json"

    proc = subprocess.run(
        [
            sys.executable,
            "-m",
            "worker.cli",
            "--input",
            str(in_so),
            "--output",
            str(out_dir),
            "--tool",
            "elf_only",
            "--status-file",
            str(status_file),
        ],
        cwd=str(BACKEND_DIR),
        capture_output=True,
        text=True,
    )
    assert proc.returncode == 0, proc.stdout + proc.stderr
    status = json.loads(status_file.read_text(encoding="utf-8"))
    assert status["status"] == "completed"
    assert (out_dir / "metadata.json").is_file()
    assert (out_dir / "log.txt").is_file()

