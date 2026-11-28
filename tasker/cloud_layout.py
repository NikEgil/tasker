"""Единая раскладка файлов в облаке/SFTP: папки проектов и читаемые имена.

Совпадает с Android-версией: `tasker_files/<проект>/<имя>_<дата>_<id>.<ext>`.
"""

from __future__ import annotations

import re
from pathlib import Path
from typing import Any

_INVALID = re.compile(r'[\\/:*?"<>|\x00-\x1f]')


def sanitize_segment(value: str, fallback: str) -> str:
    cleaned = _INVALID.sub("_", value).strip().strip(".")[:60]
    return cleaned or fallback


def display_path(record: dict[str, Any]) -> str:
    project = sanitize_segment(str(record.get("project_name") or ""), "Без проекта")
    original = sanitize_segment(str(record.get("filename") or ""), "file")
    dot = original.rfind(".")
    if dot > 0:
        base, extension = original[:dot][:60], original[dot:][:12]
    else:
        base, extension = original[:60], ""
    date = re.sub(r"[^0-9-]", "", str(record.get("created_at") or "")[:10]) or "unknown"
    return f"{project}/{base}_{date}{extension}"


def _unique(desired: str, used: set[str]) -> str:
    if desired not in used:
        used.add(desired)
        return desired
    folder, _, name = desired.rpartition("/")
    dot = name.rfind(".")
    if dot > 0:
        base, extension = name[:dot], name[dot:]
    else:
        base, extension = name, ""
    index = 2
    while True:
        candidate = f"{base}_{index}{extension}" if not folder else f"{folder}/{base}_{index}{extension}"
        if candidate not in used:
            used.add(candidate)
            return candidate
        index += 1


def plan_remote_paths(
    records: list[dict[str, Any]],
    previous_files: list[dict[str, Any]] | None,
) -> list[dict[str, Any]]:
    known = {
        str(item.get("storage_path")): str(item.get("remote_path") or "")
        for item in (previous_files or [])
        if isinstance(item, dict)
    }
    used: set[str] = set()
    result: list[dict[str, Any]] = []
    for record in records:
        storage = str(record.get("storage_path") or "")
        previous = known.get(storage, "")
        desired = previous if "/" in previous else display_path(record)
        remote = _unique(desired, used)
        result.append(
            {
                "storage_path": storage,
                "remote_path": remote,
                "size": int(record.get("size") or 0),
                "filename": record.get("filename") or "",
                "project_name": record.get("project_name") or "",
            }
        )
    return result
