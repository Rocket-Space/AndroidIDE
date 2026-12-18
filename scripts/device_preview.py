#!/usr/bin/env python3

import argparse
import os
import shlex
import subprocess
import sys

RISH_CANDIDATES = [
    os.path.expanduser("~/rish/rish"),
    "/data/data/com.termux/files/home/rish/rish",
    "rish",
]

REMOTE_TMP = "/data/local/tmp/aid-preview"


def find_rish():
    for candidate in RISH_CANDIDATES:
        if candidate == "rish":
            from shutil import which
            if which("rish"):
                return "rish"
        elif os.path.isfile(candidate) and os.access(candidate, os.X_OK):
            return candidate
    sys.exit("error: rish (Shizuku shell) not found")


def shell(command):
    rish = find_rish()
    return subprocess.run([rish, "-c", command], capture_output=True)


def run(command, check=True):
    result = shell(command)
    if check and result.returncode != 0:
        sys.stderr.write(result.stderr.decode("utf-8", "replace"))
        sys.exit(result.returncode)
    return result.stdout


def shot(path):
    run(f"mkdir -p {REMOTE_TMP}; screencap -p {REMOTE_TMP}/screen.png")
    for _ in range(3):
        data = run(f"cat {REMOTE_TMP}/screen.png", check=False)
        if data.startswith(b"\x89PNG") and data[-8:-4] == b"IEND":
            with open(path, "wb") as stream:
                stream.write(data)
            print(os.path.abspath(path))
            return
    sys.exit("error: could not capture the screen")


def ui(path):
    dump = b""
    for _ in range(2):
        dump = run(
            f"uiautomator dump {REMOTE_TMP}/ui.xml >/dev/null 2>&1; cat {REMOTE_TMP}/ui.xml",
            check=False,
        )
        if dump.startswith(b"<?xml") and dump.rstrip().endswith(b"</hierarchy>"):
            break
    if not dump.startswith(b"<?xml"):
        sys.exit("error: could not dump the UI hierarchy")
    with open(path, "wb") as stream:
        stream.write(dump)
    print(os.path.abspath(path))


def top():
    output = run("dumpsys activity activities | grep topResumedActivity | head -1", check=False)
    print(output.decode("utf-8", "replace").strip())


def main():
    parser = argparse.ArgumentParser(description="Live control of the device UI from the terminal")
    sub = parser.add_subparsers(dest="command", required=True)

    p = sub.add_parser("shot")
    p.add_argument("-o", "--out", default="screen.png")

    p = sub.add_parser("ui")
    p.add_argument("-o", "--out", default="ui.xml")

    sub.add_parser("top")

    p = sub.add_parser("tap")
    p.add_argument("x", type=int)
    p.add_argument("y", type=int)

    p = sub.add_parser("long-press")
    p.add_argument("x", type=int)
    p.add_argument("y", type=int)
    p.add_argument("-d", "--duration", type=int, default=700)

    p = sub.add_parser("swipe")
    p.add_argument("x1", type=int)
    p.add_argument("y1", type=int)
    p.add_argument("x2", type=int)
    p.add_argument("y2", type=int)
    p.add_argument("-d", "--duration", type=int, default=300)

    p = sub.add_parser("text")
    p.add_argument("value")

    p = sub.add_parser("key")
    p.add_argument("name")

    p = sub.add_parser("launch")
    p.add_argument("package")

    p = sub.add_parser("stop")
    p.add_argument("package")

    p = sub.add_parser("install")
    p.add_argument("apk")

    sub.add_parser("apps")

    args = parser.parse_args()

    if args.command == "shot":
        shot(args.out)
    elif args.command == "ui":
        ui(args.out)
    elif args.command == "top":
        top()
    elif args.command == "tap":
        run(f"input tap {args.x} {args.y}")
    elif args.command == "long-press":
        run(f"input swipe {args.x} {args.y} {args.x} {args.y} {args.duration}")
    elif args.command == "swipe":
        run(f"input swipe {args.x1} {args.y1} {args.x2} {args.y2} {args.duration}")
    elif args.command == "text":
        run(f"input text {shlex.quote(args.value.replace(' ', '%s'))}")
    elif args.command == "key":
        run(f"input keyevent {shlex.quote(args.name)}")
    elif args.command == "launch":
        run(
            f"monkey -p {shlex.quote(args.package)} "
            f"-c android.intent.category.LAUNCHER 1 >/dev/null 2>&1"
        )
    elif args.command == "stop":
        run(f"am force-stop {shlex.quote(args.package)}")
    elif args.command == "install":
        apk = os.path.abspath(args.apk)
        if not os.path.isfile(apk):
            sys.exit(f"error: {apk} does not exist")
        remote = f"{REMOTE_TMP}/install.apk"
        run(f"mkdir -p {REMOTE_TMP}")
        with open(apk, "rb") as stream:
            rish = find_rish()
            process = subprocess.run(
                [rish, "-c", f"cat > {remote}"],
                stdin=stream,
                capture_output=True,
            )
        if process.returncode != 0:
            sys.exit(process.stderr.decode("utf-8", "replace"))
        print(run(f"cmd package install -r -d --user 0 {remote}").decode("utf-8", "replace"))
    elif args.command == "apps":
        print(run("pm list packages -3").decode("utf-8", "replace"))


if __name__ == "__main__":
    main()
