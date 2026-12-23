#!/usr/bin/env python3
"""
Investigation script 1: Inspect the container environment for JDK, Gradle,
Android SDK, and system packages needed to build and test the Compose
Multiplatform / Room KMP / Ktor project.
"""
import os
import platform
import shutil
import subprocess


def run_cmd(cmd: list[str]) -> str:
    try:
        res = subprocess.run(cmd, capture_output=True, text=True, timeout=15)
        return (res.stdout + res.stderr).strip()
    except Exception as exc:
        return f"Error: {exc}"


def main() -> None:
    print("=== System Info ===")
    print("Platform:", platform.platform())
    print("Architecture:", platform.machine())

    print("\n=== Tool Availability ===")
    for tool in ["java", "javac", "gradle", "kotlin", "sdkmanager", "adb", "git", "curl", "unzip", "sqlite3"]:
        path = shutil.which(tool)
        print(f"{tool}: {path}")

    print("\n=== Common SDK / JVM Directories ===")
    candidate_dirs = [
        "/usr/lib/jvm",
        "/opt",
        os.path.expanduser("~/.sdkman"),
        os.path.expanduser("~/Android/Sdk"),
        "/usr/local/android-sdk",
        "/opt/android-sdk",
    ]
    for d in candidate_dirs:
        if os.path.exists(d):
            print(f"{d} exists -> {os.listdir(d)[:10]}")
        else:
            print(f"{d} (not found)")

    print("\n=== OS Release ===")
    if os.path.exists("/etc/os-release"):
        with open("/etc/os-release") as f:
            print(f.read().strip())


if __name__ == "__main__":
    main()
