#!/usr/bin/env python3
"""
Servidor de teste para o ModSync.

Serve a pasta `server/` via HTTP, com suporte a requisições Range
(necessário para testar a retomada de downloads interrompidos) e gera
arquivos .jar de exemplo com tamanhos realistas na primeira execução.

Uso:
    python3 serve.py                # http://0.0.0.0:8080
    python3 serve.py --port 9000
"""

import argparse
import json
import os
import re
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer

BASE_DIR = os.path.dirname(os.path.abspath(__file__))
MODS_DIR = os.path.join(BASE_DIR, "mods")
MANIFEST = os.path.join(MODS_DIR, "manifest.json")


def ensure_dummy_mods() -> None:
    """Cria arquivos de exemplo com o tamanho declarado no manifesto."""
    if not os.path.exists(MANIFEST):
        return
    with open(MANIFEST, encoding="utf-8") as handle:
        manifest = json.load(handle)
    for mod in manifest.get("mods", []):
        name = mod.get("file") or mod.get("name")
        size = int(mod.get("size") or 1024 * 1024)
        if not name:
            continue
        target = os.path.join(MODS_DIR, os.path.basename(name))
        if not os.path.exists(target):
            print(f"  gerando {name} ({size / 1024 / 1024:.1f} MB)")
            with open(target, "wb") as out:
                remaining = size
                while remaining > 0:
                    chunk = os.urandom(min(64 * 1024, remaining))
                    out.write(chunk)
                    remaining -= len(chunk)


class RangeRequestHandler(SimpleHTTPRequestHandler):
    """SimpleHTTPRequestHandler + HTTP Range (download retomável)."""

    def __init__(self, *args, **kwargs):
        super().__init__(*args, directory=BASE_DIR, **kwargs)

    def send_head(self):
        path = self.translate_path(self.path)
        if os.path.isdir(path) or not os.path.exists(path):
            return super().send_head()

        size = os.path.getsize(path)
        start, end = 0, size - 1
        partial = False

        header = self.headers.get("Range")
        if header:
            match = re.match(r"bytes=(\d*)-(\d*)", header.strip())
            if match:
                first, last = match.groups()
                if first:
                    start = int(first)
                    end = int(last) if last else size - 1
                elif last:
                    start = max(0, size - int(last))
                start = max(0, min(start, size - 1))
                end = max(start, min(end, size - 1))
                partial = True

        length = end - start + 1
        self.send_response(206 if partial else 200)
        self.send_header("Content-Type", self.guess_type(path))
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Content-Length", str(length))
        if partial:
            self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
        self.end_headers()

        self._range_start = start
        self._range_length = length
        return open(path, "rb")

    def copyfile(self, source, outputfile):
        start = getattr(self, "_range_start", 0)
        remaining = getattr(self, "_range_length", None)
        source.seek(start)
        while remaining is None or remaining > 0:
            chunk_size = 64 * 1024 if remaining is None else min(64 * 1024, remaining)
            chunk = source.read(chunk_size)
            if not chunk:
                break
            outputfile.write(chunk)
            if remaining is not None:
                remaining -= len(chunk)

    def log_message(self, fmt, *args):
        print(f"  {self.address_string()} - {fmt % args}")


def main() -> None:
    parser = argparse.ArgumentParser(description="Servidor de teste de mods do ModSync")
    parser.add_argument("--host", default="0.0.0.0")
    parser.add_argument("--port", type=int, default=8080)
    args = parser.parse_args()

    print("Preparando arquivos de exemplo...")
    ensure_dummy_mods()

    server = ThreadingHTTPServer((args.host, args.port), RangeRequestHandler)
    print(f"\nServidor de mods ativo em http://{args.host}:{args.port}")
    print(f"Manifesto: http://<seu-ip>:{args.port}/mods/manifest.json")
    print("Ctrl+C para encerrar.\n")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nEncerrado.")
    finally:
        server.server_close()


if __name__ == "__main__":
    main()
