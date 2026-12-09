#!/usr/bin/env python3
"""Increment Android versionCode and semantic patch version in app/build.gradle.kts."""
from pathlib import Path
import re
import sys

gradle_file = Path("app/build.gradle.kts")
if not gradle_file.is_file():
    sys.exit("ERROR: app/build.gradle.kts not found. Run this script from the repository root.")

text = gradle_file.read_text(encoding="utf-8")

code_re = re.compile(r"(?m)^(\\s*versionCode\\s*=\\s*)(\\d+)(\\s*(?://.*)?$)")
name_re = re.compile(r'(?m)^(\\s*versionName\\s*=\\s*)"([^"]+)"(\\s*(?://.*)?$)')

code_match = code_re.search(text)
name_match = name_re.search(text)
if not code_match or not name_match:
    sys.exit("ERROR: Could not locate literal versionCode and versionName in app/build.gradle.kts.")

old_code = int(code_match.group(2))
new_code = old_code + 1

parts = name_match.group(2).split(".")
if not all(part.isdigit() for part in parts) or len(parts) not in (2, 3):
    sys.exit(f"ERROR: versionName '{name_match.group(2)}' must be MAJOR.MINOR or MAJOR.MINOR.PATCH.")
if len(parts) == 2:
    parts.append("0")
parts[2] = str(int(parts[2]) + 1)
new_name = ".".join(parts)

text = code_re.sub(lambda m: f"{m.group(1)}{new_code}{m.group(3)}", text, count=1)
text = name_re.sub(lambda m: f'{m.group(1)}"{new_name}"{m.group(3)}', text, count=1)
gradle_file.write_text(text, encoding="utf-8")

print(f"Android version updated: versionCode {old_code} -> {new_code}; versionName -> {new_name}")
