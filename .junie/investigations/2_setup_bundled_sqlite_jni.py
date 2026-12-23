#!/usr/bin/env python3
"""
Investigation script 2: Locate and install the Linux x86_64 `libsqliteJni.so`
from Google Maven's `androidx.sqlite:sqlite-bundled-jvm:2.5.0-alpha11` artifact
into `/usr/lib/x86_64-linux-gnu/jni/` so that `BundledSQLiteDriver` can run
in-memory Room KMP tests directly on the host Linux JVM.
"""
import os
import subprocess
import tempfile
import urllib.request
import zipfile

MAVEN_BASE = "https://dl.google.com/android/maven2/androidx/sqlite/sqlite-bundled-jvm/2.5.0-alpha11"
JAR_URLS = [
    f"{MAVEN_BASE}/sqlite-bundled-jvm-2.5.0-alpha11.jar",
]


def main() -> None:
    target_dir = "/usr/lib/x86_64-linux-gnu/jni"
    subprocess.run(["sudo", "mkdir", "-p", target_dir], check=True)
    with tempfile.TemporaryDirectory() as tmp:
        jar_path = os.path.join(tmp, "sqlite-bundled-jvm.jar")
        urllib.request.urlretrieve(JAR_URLS[0], jar_path)
        with zipfile.ZipFile(jar_path, "r") as zf:
            names = zf.namelist()
            print("Entries in sqlite-bundled-jvm:", [n for n in names if ".so" in n or "sqlite" in n])
            for name in names:
                if name == "natives/linux_x64/libsqliteJni.so":
                    print(f"Extracting {name} -> {target_dir}/libsqliteJni.so")
                    data = zf.read(name)
                    out_file = os.path.join(tmp, "libsqliteJni.so")
                    with open(out_file, "wb") as f:
                        f.write(data)
                    subprocess.run(["sudo", "cp", out_file, os.path.join(target_dir, "libsqliteJni.so")], check=True)
                    subprocess.run(["sudo", "chmod", "755", os.path.join(target_dir, "libsqliteJni.so")], check=True)
                    break


if __name__ == "__main__":
    main()
