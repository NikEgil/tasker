#!/usr/bin/env python3
"""Запуск всех сценарных тестов Tasker одной командой."""

from __future__ import annotations

import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TESTS = (
    "smoke_test.py",
    "storage_test.py",
    "lifecycle_test.py",
)


def main() -> int:
    failed: list[str] = []
    for name in TESTS:
        path = Path(__file__).resolve().parent / name
        print(f"\n=== {name} ===", flush=True)
        completed = subprocess.run([sys.executable, str(path)], cwd=ROOT)
        if completed.returncode != 0:
            failed.append(name)
    print()
    if failed:
        print("Не прошли: " + ", ".join(failed))
        return 1
    print(f"Все тесты пройдены: {len(TESTS)} файлов")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
