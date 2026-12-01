"""SFTP-синхронизация Windows-версии (единый формат с Android)."""

from __future__ import annotations

import base64
import hashlib
import json
import os
import shutil
import tempfile
from pathlib import Path
from typing import Any, Callable

from .cloud_layout import plan_remote_paths

DB_NAME = "tasker.db"
FILES_NAME = "tasker_files"
MANIFEST_NAME = "sync-meta.json"
SCHEMA_VERSION = 5

ProgressHandler = Callable[[dict[str, Any]], None]


class SftpError(Exception):
    """Ошибка SFTP-синхронизации."""


def _sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def _now() -> str:
    from datetime import datetime, timezone

    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def _manifest_json(manifest: dict[str, Any]) -> str:
    return json.dumps(manifest, ensure_ascii=False, indent=2)


class SftpConnection:
    def __init__(self, transport, sftp, fingerprint: str):
        self.transport = transport
        self.sftp = sftp
        self.fingerprint = fingerprint

    def close(self) -> None:
        try:
            self.sftp.close()
        finally:
            try:
                self.transport.close()
            except Exception:
                pass


def connect(settings: dict[str, Any], timeout: int = 20) -> SftpConnection:
    import paramiko

    host = str(settings.get("sftp_host") or "").strip()
    port = int(settings.get("sftp_port") or 22)
    user = str(settings.get("sftp_user") or "").strip()
    password = str(settings.get("sftp_password") or "")
    if not host or not user or not password:
        raise SftpError("Укажите хост, пользователя и пароль SFTP")

    transport = None
    try:
        transport = paramiko.Transport((host, port))
        transport.start_client(timeout=timeout)
        transport.auth_password(user, password)
        sftp = paramiko.SFTPClient.from_transport(transport)
        key = transport.get_remote_server_key()
        digest = hashlib.sha256(key.asbytes()).digest()
        fingerprint = "SHA256:" + base64.b64encode(digest).decode().rstrip("=")
        pinned = str(settings.get("sftp_fingerprint") or "").strip()
        if pinned and pinned != fingerprint:
            sftp.close()
            transport.close()
            raise SftpError(
                f"Отпечаток ключа сервера изменился: {fingerprint} (ожидался {pinned})"
            )
        return SftpConnection(transport, sftp, fingerprint)
    except SftpError:
        raise
    except Exception as exc:  # noqa: BLE001
        if transport is not None:
            try:
                transport.close()
            except Exception:
                pass
        raise SftpError(f"Нет связи с сервером: {exc}") from exc


def _root(settings: dict[str, Any]) -> str:
    return str(settings.get("sftp_root") or "tasker").strip().strip("/") or "tasker"


def _emit(on_progress: ProgressHandler | None, **values: Any) -> None:
    if on_progress:
        on_progress(values)


def _mkdirs(sftp: "paramiko.SFTPClient", path: str) -> None:
    parts = [p for p in path.split("/") if p]
    current = ""
    for part in parts:
        current = f"{current}/{part}" if current else part
        try:
            sftp.stat(current)
        except FileNotFoundError:
            try:
                sftp.mkdir(current)
            except OSError:
                pass


def _exists(sftp: "paramiko.SFTPClient", path: str) -> bool:
    try:
        sftp.stat(path)
        return True
    except FileNotFoundError:
        return False


def _size(sftp: "paramiko.SFTPClient", path: str) -> int:
    try:
        return int(sftp.stat(path).st_size)
    except FileNotFoundError:
        return 0


def _read_manifest(sftp: "paramiko.SFTPClient", path: str) -> dict[str, Any] | None:
    if not _exists(sftp, path):
        return None
    fd, tmp_path = tempfile.mkstemp(suffix=".json")
    os.close(fd)
    try:
        sftp.get(path, tmp_path)
        data = json.loads(Path(tmp_path).read_text(encoding="utf-8"))
    finally:
        Path(tmp_path).unlink(missing_ok=True)
    return data if isinstance(data, dict) else None


def _write_manifest(sftp: "paramiko.SFTPClient", path: str, manifest: dict[str, Any]) -> None:
    with tempfile.NamedTemporaryFile("w", delete=False, encoding="utf-8") as tmp:
        tmp.write(_manifest_json(manifest))
        tmp_path = tmp.name
    try:
        sftp.put(tmp_path, path)
    finally:
        Path(tmp_path).unlink(missing_ok=True)


def remote_manifest(settings: dict[str, Any]) -> dict[str, Any] | None:
    conn = connect(settings, timeout=8)
    try:
        base = _root(settings)
        return _read_manifest(conn.sftp, f"{base}/{MANIFEST_NAME}")
    finally:
        conn.close()


def send(
    db,
    settings: dict[str, Any],
    device_name: str,
    on_progress: ProgressHandler | None = None,
) -> dict[str, Any]:
    conn = connect(settings)
    try:
        sftp = conn.sftp
        base = _root(settings)
        _mkdirs(sftp, base)
        _mkdirs(sftp, f"{base}/{FILES_NAME}")

        previous = _read_manifest(sftp, f"{base}/{MANIFEST_NAME}")
        records = db.attachment_records()
        plans = plan_remote_paths(
            records,
            previous.get("files") if previous else None,
        )
        total_files = len(plans) + 1  # вложения + база
        remote_files: dict[str, Any] = {}

        _emit(on_progress, stage="Файлы", done=0, total=total_files, bytes_done=0, bytes_total=0)
        done = 0
        for plan in plans:
            storage = plan["storage_path"]
            local = db._attachment_path(storage)
            if not local.is_file():
                raise SftpError(f"Не найден локальный файл вложения: {storage}")
            remote = f"{base}/{FILES_NAME}/{plan['remote_path']}"
            folder = remote.rsplit("/", 1)[0]
            _mkdirs(sftp, folder)
            file_size = local.stat().st_size
            if _size(sftp, remote) != file_size:
                def on_put(transferred, total, _done=done, _size=file_size):
                    _emit(
                        on_progress,
                        stage="Файлы",
                        done=_done,
                        total=total_files,
                        bytes_done=int(transferred),
                        bytes_total=int(_size),
                    )
                sftp.put(str(local), remote, callback=on_put)
            done += 1
            _emit(on_progress, stage="Файлы", done=done, total=total_files, bytes_done=0, bytes_total=0)
            remote_files[storage] = {
                "storage_path": storage,
                "remote_path": plan["remote_path"],
                "size": file_size,
            }

        _emit(on_progress, stage="База данных", done=done, total=total_files, bytes_done=0, bytes_total=0)
        db_bytes = b""
        with tempfile.TemporaryDirectory(prefix="tasker-sftp-") as tmp:
            db_path = Path(tmp) / DB_NAME
            db.backup_to(db_path)
            db_bytes = db_path.read_bytes()
            def on_put_db(transferred, total):
                _emit(
                    on_progress,
                    stage="База данных",
                    done=done,
                    total=total_files,
                    bytes_done=int(transferred),
                    bytes_total=int(total),
                )
            sftp.put(str(db_path), f"{base}/{DB_NAME}", callback=on_put_db)
        done += 1
        _emit(on_progress, stage="Манифест", done=done, total=total_files, bytes_done=0, bytes_total=0)

        manifest = {
            "format": 1,
            "provider": "sftp",
            "version": int((previous or {}).get("version", 0)) + 1,
            "device": device_name,
            "updated_at": _now(),
            "sha256": _sha256(db_bytes),
            "size": len(db_bytes),
            "schema": SCHEMA_VERSION,
            "attachments": len(plans),
            "attachments_size": sum(plan["size"] for plan in plans),
            "files": list(remote_files.values()),
        }
        _write_manifest(sftp, f"{base}/{MANIFEST_NAME}", manifest)
        _emit(on_progress, stage="Готово", done=total_files, total=total_files, bytes_done=0, bytes_total=0)
        return manifest
    finally:
        conn.close()


def receive(
    db,
    settings: dict[str, Any],
    on_progress: ProgressHandler | None = None,
) -> dict[str, Any]:
    conn = connect(settings)
    try:
        sftp = conn.sftp
        base = _root(settings)
        _emit(on_progress, stage="Манифест", done=0, total=1, bytes_done=0, bytes_total=0)
        manifest = _read_manifest(sftp, f"{base}/{MANIFEST_NAME}")
        if not manifest:
            raise SftpError("На SFTP-сервере нет резервной копии Tasker")

        files = manifest.get("files", [])
        total_files = 1 + len(files)  # база + вложения

        with tempfile.TemporaryDirectory(prefix="tasker-sftp-") as tmp:
            root = Path(tmp)
            db_path = root / DB_NAME
            files_root = root / FILES_NAME

            def on_get_db(transferred, total):
                _emit(
                    on_progress,
                    stage="База данных",
                    done=0,
                    total=total_files,
                    bytes_done=int(transferred),
                    bytes_total=int(total),
                )
            sftp.get(f"{base}/{DB_NAME}", str(db_path), callback=on_get_db)
            _emit(on_progress, stage="Файлы", done=1, total=total_files, bytes_done=0, bytes_total=0)

            files_root.mkdir(parents=True, exist_ok=True)
            done = 1
            # Файлы, которые уже есть локально и совпадают по размеру, копируем
            # в staging без повторного скачивания.
            to_download: list[dict[str, Any]] = []
            for entry in files:
                storage = str(entry.get("storage_path") or "")
                remote = str(entry.get("remote_path") or "")
                if not storage or not remote:
                    raise SftpError("Некорректный манифест: нет пути файла")
                relative = Path(storage)
                if relative.is_absolute() or ".." in relative.parts:
                    raise SftpError("Некорректный путь вложения в манифесте")
                expected = int(entry.get("size") or 0)
                local = db.files_dir / relative
                target = files_root / relative
                target.parent.mkdir(parents=True, exist_ok=True)
                if local.is_file() and local.stat().st_size == expected:
                    shutil.copy2(local, target)
                    done += 1
                    _emit(on_progress, stage="Файлы", done=done, total=total_files, bytes_done=0, bytes_total=0)
                else:
                    to_download.append({"entry": entry, "relative": relative, "expected": expected})
            for item in to_download:
                entry = item["entry"]
                relative = item["relative"]
                expected = item["expected"]
                remote = str(entry.get("remote_path") or "")
                target = files_root / relative
                def on_get(transferred, total, _done=done, _expected=expected):
                    _emit(
                        on_progress,
                        stage="Файлы",
                        done=_done,
                        total=total_files,
                        bytes_done=int(transferred),
                        bytes_total=int(total or _expected),
                    )
                sftp.get(f"{base}/{FILES_NAME}/{remote}", str(target), callback=on_get)
                done += 1
                _emit(on_progress, stage="Файлы", done=done, total=total_files, bytes_done=0, bytes_total=0)
            _emit(on_progress, stage="Замена базы", done=done, total=total_files, bytes_done=0, bytes_total=0)
            info = db.replace_from_snapshot(db_path, files_root)
        _emit(on_progress, stage="Готово", done=total_files, total=total_files, bytes_done=0, bytes_total=0)
        return {"ok": True, "manifest": manifest, "info": info}
    finally:
        conn.close()
