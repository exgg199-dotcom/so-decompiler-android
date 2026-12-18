"""Static ELF inspection utilities backed by pyelftools."""

from __future__ import annotations

import hashlib
import os
import re
from typing import Any

from elftools.common.exceptions import ELFError
from elftools.elf.constants import P_FLAGS, SH_FLAGS
from elftools.elf.dynamic import DynamicSection
from elftools.elf.elffile import ELFFile
from elftools.elf.sections import SymbolTableSection

_ASCII_STR_RE = re.compile(rb"[\x20-\x7e]{5,}")


def _sha256_file(path: str) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def _format_sh_flags(flags: int) -> str:
    parts = []
    if flags & SH_FLAGS.SHF_WRITE:
        parts.append("W")
    if flags & SH_FLAGS.SHF_ALLOC:
        parts.append("A")
    if flags & SH_FLAGS.SHF_EXECINSTR:
        parts.append("X")
    if flags & SH_FLAGS.SHF_MERGE:
        parts.append("M")
    if flags & SH_FLAGS.SHF_STRINGS:
        parts.append("S")
    return "".join(parts)


def _extract_strings(path: str, max_strings: int = 2000, max_scan_bytes: int = 16 * 1024 * 1024) -> list[str]:
    seen: set[str] = set()
    results: list[str] = []
    with open(path, "rb") as f:
        data = f.read(max_scan_bytes)
    for match in _ASCII_STR_RE.finditer(data):
        s = match.group(0).decode("ascii", errors="ignore")
        if s not in seen:
            seen.add(s)
            results.append(s[:256])
            if len(results) >= max_strings:
                break
    return results


def inspect_elf(path: str, max_symbols: int = 3000, max_strings: int = 2000) -> dict[str, Any]:
    """Return structured metadata for an ELF binary (.so)."""
    file_size = os.path.getsize(path)
    sha256 = _sha256_file(path)

    info: dict[str, Any] = {
        "file_name": os.path.basename(path),
        "file_size": file_size,
        "sha256": sha256,
        "is_elf": False,
        "arch": "unknown",
        "bits": 0,
        "endian": "unknown",
        "elf_type": "unknown",
        "os_abi": "unknown",
        "entry_point": "0x0",
        "soname": "",
        "stripped": True,
        "build_id": "",
        "security": {
            "pie": False,
            "nx": False,
            "relro": "none",
            "canary": False,
        },
        "dependencies": [],
        "sections": [],
        "exports": [],
        "imports": [],
        "strings": [],
        "ghidra_functions": [],
        "angr_functions": [],
    }

    try:
        with open(path, "rb") as f:
            elf = ELFFile(f)
            info["is_elf"] = True
            info["arch"] = str(elf.get_machine_arch())
            info["bits"] = int(elf.elfclass)
            info["endian"] = "little" if elf.little_endian else "big"
            info["elf_type"] = str(elf.header["e_type"])
            info["os_abi"] = str(elf.header["e_ident"]["EI_OSABI"])
            info["entry_point"] = hex(int(elf.header["e_entry"]))
            info["security"]["pie"] = elf.header["e_type"] == "ET_DYN"

            has_relro = False
            bind_now = False

            for seg in elf.iter_segments():
                p_type = seg["p_type"]
                if p_type == "PT_GNU_STACK":
                    info["security"]["nx"] = not bool(seg["p_flags"] & P_FLAGS.PF_X)
                elif p_type == "PT_GNU_RELRO":
                    has_relro = True
                elif p_type == "PT_NOTE":
                    try:
                        for note in seg.iter_notes():
                            if note["n_type"] == "NT_GNU_BUILD_ID":
                                desc = note["n_desc"]
                                info["build_id"] = desc if isinstance(desc, str) else str(desc)
                    except Exception:
                        pass

            for sec in elf.iter_sections():
                sec_name = sec.name or ""
                if sec_name:
                    info["sections"].append(
                        {
                            "name": sec_name,
                            "type": str(sec["sh_type"]),
                            "address": hex(int(sec["sh_addr"])),
                            "size": int(sec["sh_size"]),
                            "flags": _format_sh_flags(int(sec["sh_flags"])),
                        }
                    )

                if sec_name == ".symtab":
                    info["stripped"] = False

                if isinstance(sec, DynamicSection):
                    for tag in sec.iter_tags():
                        if tag.entry.d_tag == "DT_NEEDED":
                            info["dependencies"].append(str(tag.needed))
                        elif tag.entry.d_tag == "DT_SONAME":
                            info["soname"] = str(tag.soname)
                        elif tag.entry.d_tag == "DT_BIND_NOW":
                            bind_now = True
                        elif tag.entry.d_tag == "DT_FLAGS" and (int(tag.entry.d_val) & 0x8):
                            bind_now = True
                        elif tag.entry.d_tag == "DT_FLAGS_1" and (int(tag.entry.d_val) & 0x1):
                            bind_now = True

                if isinstance(sec, SymbolTableSection) and sec.name == ".dynsym":
                    for sym in sec.iter_symbols():
                        name = sym.name
                        if not name:
                            continue
                        if name == "__stack_chk_fail":
                            info["security"]["canary"] = True
                        st_info = sym["st_info"]
                        sym_entry = {
                            "name": name,
                            "address": hex(int(sym["st_value"])),
                            "size": int(sym["st_size"]),
                            "type": str(st_info["type"]),
                            "bind": str(st_info["bind"]),
                        }
                        if sym["st_shndx"] == "SHN_UNDEF":
                            if len(info["imports"]) < max_symbols:
                                info["imports"].append(sym_entry)
                        else:
                            if len(info["exports"]) < max_symbols:
                                info["exports"].append(sym_entry)

            if has_relro:
                info["security"]["relro"] = "full" if bind_now else "partial"

            info["exports"].sort(key=lambda s: int(s["address"], 16))
            info["imports"].sort(key=lambda s: s["name"])
    except ELFError as exc:
        info["error"] = f"Invalid ELF file: {exc}"
        return info

    info["strings"] = _extract_strings(path, max_strings=max_strings)
    return info
