#!/usr/bin/env python3
import argparse
import fcntl
import json
import os
import subprocess
import sys
import time
import uuid

PACKAGE = "org.rocket.bridgeclient"
COMPONENT = f"{PACKAGE}/.BridgeActivity"
PROTOCOL_VERSION = "1.0"
MAX_PAYLOAD = 64 * 1024
MAX_RESPONSE = 64 * 1024

DOWNLOAD_DIR = os.path.expanduser("~/storage/shared/Download")
LOCK_PATH = os.path.join(
    os.environ.get("TMPDIR", "/data/data/com.termux/files/usr/tmp"),
    "rocket-bridge-client.lock",
)

EXIT_CODES = {
    "APK_NOT_INSTALLED": 10,
    "APK_LAUNCH_FAILED": 11,
    "RESPONSE_TIMEOUT": 12,
    "RESPONSE_NOT_FOUND": 13,
    "INVALID_JSON": 14,
    "REQUEST_ID_MISMATCH": 15,
    "NONCE_MISMATCH": 16,
    "INVALID_RESPONSE": 17,
    "PAYLOAD_TOO_LARGE": 18,
    "PERMISSION_DENIED": 19,
    "INTERNAL_ERROR": 20,
}


class ClientError(Exception):
    def __init__(self, code, message, detail=None):
        super().__init__(message)
        self.code = code
        self.detail = detail


def sanitize(value):
    return "".join(c if (c.isalnum() or c in "._-") else "_" for c in value)


def response_path(request_id, nonce):
    return os.path.join(
        DOWNLOAD_DIR, f"bridge-response-{sanitize(request_id)}-{sanitize(nonce)}.json"
    )


def apk_installed():
    try:
        result = subprocess.run(
            ["pm", "path", PACKAGE], capture_output=True, text=True, timeout=15
        )
    except (OSError, subprocess.SubprocessError) as error:
        raise ClientError("INTERNAL_ERROR", f"no se pudo ejecutar pm: {error}")
    return result.returncode == 0 and result.stdout.startswith("package:")


def launch(request_id, nonce, method, payload, timeout, verbose):
    if not apk_installed():
        raise ClientError("APK_NOT_INSTALLED", f"{PACKAGE} no está instalado")

    command = [
        "am", "start", "-W", "-n", COMPONENT,
        "--es", "request_id", request_id,
        "--es", "protocol_version", PROTOCOL_VERSION,
        "--es", "nonce", nonce,
        "--es", "method", method,
    ]
    if payload is not None:
        command += ["--es", "payload", payload]

    if verbose:
        print("+ " + " ".join(command), file=sys.stderr)

    try:
        result = subprocess.run(
            command, capture_output=True, text=True, timeout=max(timeout, 5)
        )
    except subprocess.TimeoutExpired:
        raise ClientError("APK_LAUNCH_FAILED", "am start no terminó a tiempo")
    except OSError as error:
        raise ClientError("APK_LAUNCH_FAILED", f"no se pudo ejecutar am: {error}")

    output = (result.stdout or "") + (result.stderr or "")
    if verbose:
        print(output.strip(), file=sys.stderr)

    if result.returncode != 0 or "Error:" in output or "Exception" in output:
        raise ClientError("APK_LAUNCH_FAILED", "am start falló", output.strip())


def read_response(path):
    if os.path.getsize(path) > MAX_RESPONSE:
        raise ClientError("INVALID_RESPONSE", "la respuesta supera 64 KiB")

    with open(path, "r", encoding="utf-8") as stream:
        raw = stream.read(MAX_RESPONSE + 1)

    if len(raw.encode("utf-8")) > MAX_RESPONSE:
        raise ClientError("INVALID_RESPONSE", "la respuesta supera 64 KiB")

    try:
        return json.loads(raw)
    except json.JSONDecodeError as error:
        raise ClientError("INVALID_JSON", f"JSON inválido: {error}", raw[:200])


def validate(response, request_id, nonce):
    if not isinstance(response, dict):
        raise ClientError("INVALID_RESPONSE", "la respuesta no es un objeto JSON")
    if response.get("protocol_version") != PROTOCOL_VERSION:
        raise ClientError("INVALID_RESPONSE", "protocol_version inesperada")
    if response.get("request_id") != request_id:
        raise ClientError(
            "REQUEST_ID_MISMATCH",
            f"request_id esperado {request_id}, recibido {response.get('request_id')}",
        )
    if response.get("nonce") != nonce:
        raise ClientError(
            "NONCE_MISMATCH",
            f"nonce esperado {nonce}, recibido {response.get('nonce')}",
        )
    if response.get("status") not in ("success", "error"):
        raise ClientError("INVALID_RESPONSE", "status inválido")
    if response.get("status") == "success" and response.get("error") is not None:
        raise ClientError("INVALID_RESPONSE", "status success con error")
    if response.get("status") == "error" and not isinstance(response.get("error"), dict):
        raise ClientError("INVALID_RESPONSE", "status error sin error estructurado")
    return response


def wait_response(request_id, nonce, deadline, poll_interval):
    path = response_path(request_id, nonce)
    seen_any = False

    while time.monotonic() < deadline:
        if os.path.exists(path):
            seen_any = True
            try:
                response = read_response(path)
            except ClientError as error:
                if error.code == "INVALID_JSON":
                    raise
                raise
            return validate(response, request_id, nonce)
        time.sleep(poll_interval)

    if seen_any:
        raise ClientError("RESPONSE_TIMEOUT", "la respuesta no llegó a validarse a tiempo")
    raise ClientError("RESPONSE_NOT_FOUND", f"no apareció la respuesta {os.path.basename(path)}")


def run_request(method, payload, request_id, nonce, timeout, poll_interval, verbose):
    start = time.monotonic()
    launch(request_id, nonce, method, payload, timeout, verbose)
    response = wait_response(request_id, nonce, start + timeout, poll_interval)
    elapsed = time.monotonic() - start
    return response, elapsed


def acquire_lock(timeout=60.0):
    try:
        handle = open(LOCK_PATH, "a+")
    except OSError as error:
        raise ClientError("INTERNAL_ERROR", f"no se pudo abrir el lock: {error}")

    deadline = time.monotonic() + timeout
    while True:
        try:
            fcntl.flock(handle.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
            return handle
        except BlockingIOError:
            if time.monotonic() >= deadline:
                handle.close()
                raise ClientError("INTERNAL_ERROR", "otro cliente mantiene el canal ocupado")
            time.sleep(0.05)


def print_result(payload, as_json, elapsed=None):
    if as_json:
        print(json.dumps(payload, ensure_ascii=False))
    else:
        print(json.dumps(payload, ensure_ascii=False, indent=2))
    if elapsed is not None:
        print(f"({elapsed * 1000:.0f} ms)", file=sys.stderr)


def build_parser():
    parser = argparse.ArgumentParser(
        description="Cliente del APK auxiliar Rocket Bridge Client"
    )
    parser.add_argument("--timeout", type=float, default=10.0)
    parser.add_argument("--poll-interval", type=float, default=0.05)
    parser.add_argument("--request-id")
    parser.add_argument("--nonce", help="solo para pruebas con fixtures")
    parser.add_argument("--json", action="store_true")
    parser.add_argument("--verbose", action="store_true")

    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("status")
    call = sub.add_parser("call")
    call.add_argument("method")
    call.add_argument("--payload", default=None)
    sub.add_parser("self-test")
    return parser


def main(argv=None):
    args = build_parser().parse_args(argv)

    if args.timeout <= 0 or args.poll_interval <= 0:
        print("timeout y poll-interval deben ser positivos", file=sys.stderr)
        return 2

    request_id = args.request_id or str(uuid.uuid4())
    nonce = args.nonce or str(uuid.uuid4())

    payload = None
    method = "status"
    if args.command == "call":
        method = args.method
        if args.payload is not None:
            try:
                json.loads(args.payload)
            except json.JSONDecodeError as error:
                print(f"payload no es JSON válido: {error}", file=sys.stderr)
                return 2
            if len(args.payload.encode("utf-8")) > MAX_PAYLOAD:
                error = ClientError("PAYLOAD_TOO_LARGE", "el payload supera 64 KiB")
                print(json.dumps({"ok": False, "code": error.code, "message": str(error)}))
                return EXIT_CODES[error.code]
            payload = args.payload

    lock = acquire_lock()
    try:
        if args.command == "self-test":
            results = []
            for index in range(2):
                response, elapsed = run_request(
                    "status", None, str(uuid.uuid4()), str(uuid.uuid4()),
                    args.timeout, args.poll_interval, args.verbose
                )
                results.append({
                    "iteration": index + 1,
                    "status": response.get("status"),
                    "elapsed_ms": round(elapsed * 1000),
                })
            print_result({"ok": True, "results": results}, args.json)
            return 0

        response, elapsed = run_request(
            method, payload, request_id, nonce,
            args.timeout, args.poll_interval, args.verbose
        )
        print_result(response, args.json, elapsed)
        return 0
    except ClientError as error:
        output = {
            "ok": False,
            "code": error.code,
            "message": str(error),
            "request_id": request_id,
        }
        if error.detail:
            output["detail"] = error.detail
        print(json.dumps(output, ensure_ascii=False))
        return EXIT_CODES.get(error.code, 20)
    finally:
        lock.close()


if __name__ == "__main__":
    sys.exit(main())
