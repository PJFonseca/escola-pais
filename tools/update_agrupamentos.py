#!/usr/bin/env python3
"""Atualiza app/src/main/assets/inovar-agrupamentos.json (lista de agrupamentos Inovar).

Só leitura e com moderação: hostnames de `*.inovarmais.com` via crt.sh e, para cada um, o endpoint público
`/consulta/api/entidade/escola` (nome e morada). Máx. 4 pedidos em simultâneo, com pequena pausa.
Entradas já existentes que não forem encontradas desta vez são mantidas.

Uso: python3 tools/update_agrupamentos.py [--dry-run]
"""
import base64
import hashlib
import hmac
import json
import re
import sys
import time
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone
from pathlib import Path

UA = "escola-pais-tools (+https://github.com/PJFonseca/escola-pais)"
KEY = b"0c24b08e-d78b-4d53-96a6-68db2bf2611f"  # chave pública do frontend Inovar
ASSET = Path(__file__).resolve().parent.parent / "app/src/main/assets/inovar-agrupamentos.json"
SUFFIX = ".inovarmais.com"
EXCLUDE = re.compile(r"demo|teste|test|formaç|formac|roadshow", re.I)
POSTCODE = re.compile(r"(\d{4})\s*-\s*(\d{3})\s+(.+)$")
DELAY = 0.3


def festmani() -> str:
    day = datetime.now(timezone.utc).strftime("%Y%m%d").encode()
    return base64.b64encode(hmac.new(KEY, day, hashlib.sha256).digest()).decode()


def fetch(url: str, headers=None, timeout=60) -> str:
    req = urllib.request.Request(url, headers={"User-Agent": UA, **(headers or {})})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return r.read().decode("utf-8", "replace")


def hostnames() -> list:
    data = json.loads(fetch("https://crt.sh/?q=%25.inovarmais.com&output=json", timeout=120))
    hosts = set()
    for row in data:
        for name in row.get("name_value", "").splitlines():
            name = name.strip().lower()
            if name.endswith(SUFFIX) and not name.startswith("*"):
                sub = name[: -len(SUFFIX)]
                if re.fullmatch(r"[a-z0-9-]+", sub):
                    hosts.add(sub)
    return sorted(hosts)


def query(host: str):
    time.sleep(DELAY)
    try:
        text = fetch(f"https://{host}{SUFFIX}/consulta/api/entidade/escola",
                     {"X-FESTMANI": festmani(), "Accept": "application/json"}, timeout=30)
        obj = json.loads(text)
    except Exception as e:  # sem rede, 404, não é Inovar, ...
        print(f"  {host}: ignorado ({type(e).__name__})", file=sys.stderr)
        return None
    if isinstance(obj, list):
        obj = obj[0] if obj else {}
    name = (obj.get("Nome") or "").strip()
    if not name or EXCLUDE.search(name) or EXCLUDE.search(host):
        return None
    m = POSTCODE.search((obj.get("Morada") or "").replace("\n", " ").strip())
    return {
        "host": host,
        "name": name,
        "postalCode": f"{m.group(1)}-{m.group(2)}" if m else "",
        "locality": m.group(3).strip().title() if m else "",
    }


def main() -> None:
    existing = {e["host"]: e for e in json.loads(ASSET.read_text("utf-8"))} if ASSET.exists() else {}
    hosts = [h for h in hostnames() if not EXCLUDE.search(h)]
    print(f"{len(hosts)} hostnames no crt.sh", file=sys.stderr)
    with ThreadPoolExecutor(max_workers=4) as pool:
        found = [r for r in pool.map(query, hosts) if r]
    merged = dict(existing)
    for e in found:
        merged[e["host"]] = e
    result = sorted(merged.values(), key=lambda e: e["name"].lower())
    print(f"{len(found)} encontrados, {len(result)} no total ({len(result) - len(existing):+d})", file=sys.stderr)
    if "--dry-run" in sys.argv:
        return
    ASSET.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", "utf-8")


if __name__ == "__main__":
    main()
