#!/usr/bin/env python3

import argparse
import os
import struct
import sys
import zipfile

PAGE_SIZE_16K = 16384

DEFAULT_REQUIRED = (
    "libandroidide_search.so",
    "libtermux.so",
    "liblocal-socket.so",
    "libtermux-bootstrap.so",
)

KNOWN_EXTERNAL = (
    "libaapt2.so",
    "libandroid-tree-sitter.so",
)

SYSTEM_LIBS = {
    "libc.so", "libm.so", "libdl.so", "liblog.so", "libz.so", "libandroid.so",
    "libstdc++.so", "libc++_shared.so", "libjnigraphics.so", "libEGL.so",
    "libGLESv2.so", "libGLESv3.so", "libOpenSLES.so", "libmediandk.so",
    "libnativewindow.so", "libvulkan.so", "libaaudio.so", "libcamera2ndk.so",
    "libneuralnetworks.so", "libsync.so", "libnativehelper.so", "ld-android.so",
    "libhidlbase.so", "libutils.so", "libcutils.so", "libbinder.so",
}

ELF_MAGIC = b"\x7fELF"
PT_LOAD = 1
PT_DYNAMIC = 2
DT_NEEDED = 1
DT_STRTAB = 5

EM_AARCH64 = 0xB7
EM_ARM = 0x28
EM_X86_64 = 0x3E

ABI_EXPECTED_MACHINE = {
    "arm64-v8a": ("AArch64", EM_AARCH64),
    "armeabi-v7a": ("ARM", EM_ARM),
    "x86_64": ("x86-64", EM_X86_64),
}

MACHINE_NAMES = {EM_AARCH64: "AArch64", EM_ARM: "ARM", EM_X86_64: "x86-64"}


class ElfError(Exception):
    pass


class Elf:

    def __init__(self, data):
        if len(data) < 52 or data[:4] != ELF_MAGIC:
            raise ElfError("not an ELF file")
        self.data = data
        self.is64 = data[4] == 2
        if not self.is64 and data[4] != 1:
            raise ElfError("invalid ELF class")
        endian = "<" if data[5] == 1 else ">"
        self.endian = endian
        if self.is64:
            (self.machine,) = struct.unpack_from(endian + "H", data, 18)
            (self.phoff,) = struct.unpack_from(endian + "Q", data, 32)
            (self.phentsize, self.phnum) = struct.unpack_from(endian + "HH", data, 54)
        else:
            (self.machine,) = struct.unpack_from(endian + "H", data, 18)
            (self.phoff,) = struct.unpack_from(endian + "I", data, 28)
            (self.phentsize, self.phnum) = struct.unpack_from(endian + "HH", data, 42)

        self.loads = []
        self.dynamic = None
        for i in range(self.phnum):
            off = self.phoff + i * self.phentsize
            if self.is64:
                (p_type, _flags, p_offset, p_vaddr, _paddr, p_filesz, _memsz, p_align) = \
                    struct.unpack_from(endian + "IIQQQQQQ", data, off)
            else:
                (p_type, p_offset, p_vaddr, _paddr, p_filesz, _memsz, _flags, p_align) = \
                    struct.unpack_from(endian + "IIIIIIII", data, off)
            if p_type == PT_LOAD:
                self.loads.append({
                    "offset": p_offset,
                    "vaddr": p_vaddr,
                    "filesz": p_filesz,
                    "align": p_align,
                })
            elif p_type == PT_DYNAMIC:
                self.dynamic = (p_offset, p_filesz)

    @property
    def max_load_align(self):
        return max((load["align"] for load in self.loads), default=0)

    def _vaddr_to_offset(self, vaddr):
        for load in self.loads:
            if load["vaddr"] <= vaddr < load["vaddr"] + load["filesz"]:
                return load["offset"] + (vaddr - load["vaddr"])
        return None

    def needed_libraries(self):
        if not self.dynamic:
            return []
        offset, size = self.dynamic
        entries = []
        step = 16 if self.is64 else 8
        fmt = self.endian + ("qQ" if self.is64 else "iI")
        for i in range(0, size, step):
            tag, value = struct.unpack_from(fmt, self.data, offset + i)
            if tag == 0:
                break
            entries.append((tag, value))

        strtab = None
        needed_offsets = []
        for tag, value in entries:
            if tag == DT_STRTAB:
                strtab = value
            elif tag == DT_NEEDED:
                needed_offsets.append(value)

        if strtab is None:
            return []
        strtab_offset = self._vaddr_to_offset(strtab)
        if strtab_offset is None:
            return []

        libs = []
        for needed in needed_offsets:
            start = strtab_offset + needed
            end = self.data.find(b"\0", start)
            if end == -1:
                continue
            libs.append(self.data[start:end].decode("utf-8", "replace"))
        return libs


def parse_apk(apk_path):
    with zipfile.ZipFile(apk_path) as apk:
        for info in apk.infolist():
            parts = info.filename.split("/")
            if len(parts) != 3 or parts[0] != "lib" or not parts[2].endswith(".so"):
                continue
            yield parts[1], parts[2], apk.read(info), info


def parse_dir(directory):
    for abi_dir in sorted(os.listdir(directory)):
        abi_path = os.path.join(directory, abi_dir)
        if not os.path.isdir(abi_path):
            continue
        for name in sorted(os.listdir(abi_path)):
            if name.endswith(".so"):
                with open(os.path.join(abi_path, name), "rb") as stream:
                    yield abi_dir, name, stream.read(), None


def zip_data_offset(apk_path, info):
    with open(apk_path, "rb") as stream:
        stream.seek(info.header_offset)
        header = stream.read(30)
        if len(header) != 30 or header[:4] != b"PK\x03\x04":
            return None
        (name_len,) = struct.unpack_from("<H", header, 26)
        (extra_len,) = struct.unpack_from("<H", header, 28)
    return info.header_offset + 30 + name_len + extra_len


def is_known_external(name):
    return name in KNOWN_EXTERNAL or name.startswith("libtree-sitter-")


def main():
    parser = argparse.ArgumentParser(
        description="Verifies the ELF and ZIP alignment of the native libraries in an APK.")
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("--apk", help="APK file to inspect")
    source.add_argument("--dir", help="directory with <abi>/*.so files")
    parser.add_argument("--required", action="append", default=None,
                        help="library that must be 16 KB aligned (repeatable)")
    parser.add_argument("--allow-compressed", action="store_true",
                        help="accept compressed .so entries (extracted on install)")
    args = parser.parse_args()

    required = set(args.required if args.required is not None else DEFAULT_REQUIRED)

    if args.apk:
        libraries = list(parse_apk(args.apk))
    elif args.dir:
        libraries = list(parse_dir(args.dir))
    else:
        parser.error("--apk or --dir must not be empty")

    if not libraries:
        print("error: no native libraries found", file=sys.stderr)
        return 2

    failures = []
    warnings = []
    packaged = {(abi, name) for abi, name, _, _ in libraries}

    print(f"{'ABI':<12} {'Library':<34} {'Machine':<8} {'LOAD aligns':<26} Status")
    print("-" * 100)

    for abi, name, data, info in sorted(libraries, key=lambda item: (item[0], item[1])):
        try:
            elf = Elf(data)
        except ElfError as error:
            failures.append(f"{abi}/{name}: invalid ELF ({error})")
            continue

        expected = ABI_EXPECTED_MACHINE.get(abi)
        machine_name = MACHINE_NAMES.get(elf.machine, hex(elf.machine))
        if expected and elf.machine != expected[1]:
            failures.append(
                f"{abi}/{name}: architecture mismatch, expected {expected[0]} "
                f"but found {machine_name}")

        aligns = ", ".join(hex(load["align"]) for load in elf.loads) or "none"
        max_align = elf.max_load_align

        missing = [lib for lib in elf.needed_libraries()
                   if lib not in SYSTEM_LIBS and (abi, lib) not in packaged
                   and lib not in required]
        if missing:
            warnings.append(f"{abi}/{name}: unresolved dependencies: {', '.join(missing)}")

        if max_align >= PAGE_SIZE_16K:
            status = "16 KB OK"
        elif name in required:
            status = "FAIL (16 KB required)"
            failures.append(
                f"{abi}/{name}: PT_LOAD alignment is {hex(max_align)}, expected >= 0x4000")
        elif is_known_external(name):
            status = "warn (external)"
            warnings.append(
                f"{abi}/{name}: external library is not 16 KB aligned ({hex(max_align)})")
        else:
            status = "warn (unknown)"
            warnings.append(f"{abi}/{name}: not 16 KB aligned ({hex(max_align)})")

        print(f"{abi:<12} {name:<34} {machine_name:<8} {aligns:<26} {status}")

        if info is not None:
            if info.compress_type == zipfile.ZIP_STORED:
                data_offset = zip_data_offset(args.apk, info)
                if (name in required and data_offset is not None
                        and data_offset % PAGE_SIZE_16K != 0):
                    failures.append(
                        f"{abi}/{name}: stored ZIP entry is not 16 KB aligned "
                        f"(data offset {hex(data_offset)})")
            elif not args.allow_compressed:
                warnings.append(
                    f"{abi}/{name}: ZIP entry is compressed; alignment depends on "
                    f"extraction at install time (extractNativeLibs)")

    print()
    if warnings:
        print("Warnings:")
        for message in warnings:
            print(f"  - {message}")
        print()

    if failures:
        print("Failures:")
        for message in failures:
            print(f"  - {message}")
        print("\nNative library verification FAILED")
        return 1

    print("Native library verification passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
