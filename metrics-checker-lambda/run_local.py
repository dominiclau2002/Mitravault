"""Local runner for metrics checker lambda."""

from __future__ import annotations

import json
import os
from pathlib import Path

from handler import lambda_handler


def _load_dotenv(file_path: Path) -> None:
    if not file_path.exists():
        return
    for line in file_path.read_text(encoding="utf-8").splitlines():
        stripped = line.strip()
        if not stripped or stripped.startswith("#") or "=" not in stripped:
            continue
        key, value = stripped.split("=", 1)
        key = key.strip()
        value = value.strip().strip('"').strip("'")
        os.environ.setdefault(key, value)


if __name__ == "__main__":
    _load_dotenv(Path(__file__).with_name(".env"))
    result = lambda_handler({}, None)
    print(json.dumps(result, indent=2))
