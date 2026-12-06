#!/usr/bin/env python3
"""Chrome Native Messaging stdio host bridging 4-byte LE framed JSON-RPC 2.0 to Kokako's /api/rpc."""
import json
import os
import struct
import sys
import urllib.request


def resolve_rpc_url() -> str:
    conf_path = os.path.expanduser("~/.kokako/conf.json")
    port = 9090
    try:
        with open(conf_path, "r", encoding="utf-8") as fh:
            cfg = json.load(fh)
            parsed = int(cfg.get("mockPort") or 9090)
            if parsed > 0:
                port = parsed
    except Exception:
        pass
    return f"http://127.0.0.1:{port}/api/rpc"


def read_frame() -> str | None:
    header = sys.stdin.buffer.read(4)
    if not header or len(header) < 4:
        return None
    length = struct.unpack("<I", header)[0]
    if length <= 0 or length > 1_048_576:
        return None
    payload = sys.stdin.buffer.read(length)
    if len(payload) < length:
        return None
    return payload.decode("utf-8")


def write_frame(text: str) -> None:
    data = text.encode("utf-8")
    sys.stdout.buffer.write(struct.pack("<I", len(data)))
    sys.stdout.buffer.write(data)
    sys.stdout.buffer.flush()


def main() -> None:
    rpc_url = resolve_rpc_url()
    while True:
        raw = read_frame()
        if raw is None:
            break
        req_id = None
        try:
            req_id = json.loads(raw).get("id")
        except Exception:
            pass
        try:
            req = urllib.request.Request(
                rpc_url,
                data=raw.encode("utf-8"),
                headers={"Content-Type": "application/json"},
                method="POST",
            )
            with urllib.request.urlopen(req, timeout=10) as resp:
                write_frame(resp.read().decode("utf-8"))
        except Exception as exc:
            err_payload = {
                "jsonrpc": "2.0",
                "id": req_id,
                "error": {
                    "code": -32001,
                    "message": f"Kokako desktop app unreachable at {rpc_url}: {exc}",
                },
            }
            write_frame(json.dumps(err_payload))


if __name__ == "__main__":
    main()
