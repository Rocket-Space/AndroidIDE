#!/usr/bin/env python3
"""Small JSON-RPC client for the AndroidIDE bridge."""
from __future__ import annotations

import argparse
import json
import socket
import sys
import time
from typing import Any

DEFAULT_SOCKET = "@rocket.androidide.bridge.v1"
MAX_LINE_BYTES = 1024 * 1024


class BridgeError(RuntimeError):
    pass


class RpcError(BridgeError):
    def __init__(self, code: int, message: str, data: Any = None) -> None:
        self.code = code
        self.message = message
        self.data = data
        super().__init__(f"JSON-RPC {code}: {message}" + (f" ({data})" if data is not None else ""))


def socket_address(name: str) -> str:
    """Convert @name (human-readable abstract socket) to Python's NUL-prefixed form."""
    if name.startswith("@"):
        return "\0" + name[1:]
    if name.startswith("\\0"):
        return "\0" + name[2:]
    return name


class BridgeClient:
    def __init__(self, name: str = DEFAULT_SOCKET, timeout: float = 3.0, retries: int = 2) -> None:
        if timeout <= 0:
            raise ValueError("timeout must be positive")
        if retries < 0 or retries > 10:
            raise ValueError("retries must be between 0 and 10")
        self.address = socket_address(name)
        self.timeout = timeout
        self.retries = retries
        self._next_id = 1

    def call(self, method: str, params: dict[str, Any] | None = None) -> Any:
        if not method or not isinstance(method, str):
            raise ValueError("method must be a non-empty string")
        request_id = self._next_id
        self._next_id += 1
        request = {
            "jsonrpc": "2.0",
            "id": request_id,
            "method": method,
            "params": params or {},
        }
        payload = json.dumps(request, separators=(",", ":"), ensure_ascii=False).encode("utf-8") + b"\n"
        if len(payload) > MAX_LINE_BYTES:
            raise BridgeError("Request exceeds 1 MiB")

        conn: socket.socket | None = None
        last_error: OSError | None = None
        for attempt in range(self.retries + 1):
            try:
                conn = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
                conn.settimeout(self.timeout)
                conn.connect(self.address)
                break
            except OSError as exc:
                last_error = exc
                if conn is not None:
                    conn.close()
                    conn = None
                if attempt < self.retries:
                    time.sleep(min(0.15 * (2 ** attempt), 0.8))
        if conn is None:
            raise BridgeError(f"Cannot connect to AndroidIDE bridge: {last_error}") from last_error

        try:
            conn.sendall(payload)
            response_bytes = bytearray()
            while b"\n" not in response_bytes:
                chunk = conn.recv(4096)
                if not chunk:
                    raise BridgeError("Bridge disconnected before returning a response")
                response_bytes.extend(chunk)
                if len(response_bytes) > MAX_LINE_BYTES:
                    raise BridgeError("Response exceeds 1 MiB")
            raw = bytes(response_bytes).split(b"\n", 1)[0]
            try:
                response = json.loads(raw.decode("utf-8"))
            except (UnicodeDecodeError, json.JSONDecodeError) as exc:
                raise BridgeError(f"Bridge returned invalid JSON: {exc}") from exc
            if not isinstance(response, dict) or response.get("jsonrpc") != "2.0":
                raise BridgeError("Bridge returned an invalid JSON-RPC envelope")
            if response.get("id") != request_id:
                raise BridgeError("Response id does not match request id")
            if "error" in response:
                error = response["error"]
                if isinstance(error, dict):
                    raise RpcError(int(error.get("code", -32603)), str(error.get("message", "Unknown error")), error.get("data"))
                raise BridgeError("Bridge returned a malformed JSON-RPC error")
            if "result" not in response:
                raise BridgeError("Bridge response is missing result")
            return response["result"]
        finally:
            conn.close()


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Call the AndroidIDE local JSON-RPC bridge")
    parser.add_argument("--socket", default=DEFAULT_SOCKET, help=f"Socket name/path (default: {DEFAULT_SOCKET})")
    parser.add_argument("--timeout", type=float, default=3.0, help="Connection/response timeout in seconds")
    parser.add_argument("--retries", type=int, default=2, help="Connection attempts after the first one")
    parser.add_argument("--json", action="store_true", help="Print compact JSON")
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("status")
    sub.add_parser("project-info")
    logs = sub.add_parser("logs")
    logs.add_argument("--limit", type=int, default=50)
    sub.add_parser("clear-logs")
    sub.add_parser("runtime")
    raw = sub.add_parser("call", help="Call an arbitrary method for testing")
    raw.add_argument("method")
    raw.add_argument("--params", default="{}", help="JSON object")
    return parser


def main(argv: list[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    if args.command == "call":
        try:
            params = json.loads(args.params)
        except json.JSONDecodeError as exc:
            print(f"Invalid --params JSON: {exc}", file=sys.stderr)
            return 2
        if not isinstance(params, dict):
            print("--params must be a JSON object", file=sys.stderr)
            return 2
        method, params = args.method, params
    elif args.command == "logs":
        method, params = "ide.logs.read", {"limit": args.limit}
    else:
        methods = {
            "status": ("ide.status", {}),
            "project-info": ("ide.project.info", {}),
            "clear-logs": ("ide.logs.clear", {}),
            "runtime": ("ide.runtime.status", {}),
        }
        method, params = methods[args.command]
    try:
        result = BridgeClient(args.socket, args.timeout, args.retries).call(method, params)
    except (BridgeError, ValueError) as exc:
        print(str(exc), file=sys.stderr)
        return 1
    print(json.dumps(result, ensure_ascii=False, indent=None if args.json else 2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
