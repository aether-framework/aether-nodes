#!/usr/bin/env python3
# Copyright (c) 2026 Splatgames.de Software and Contributors
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#     http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

"""Generates the Unicode East_Asian_Width W/F range literal used by diagnostic rendering.

The input is a local copy of https://www.unicode.org/Public/16.0.0/ucd/EastAsianWidth.txt. The Unicode release must
match the build JDK; the core guard test fails when the JDK advances and requires both the table and this URL to be
updated.
"""

from pathlib import Path
import argparse

DEFAULT_WIDE = (
    (0x3400, 0x4DBF),
    (0x4E00, 0x9FFF),
    (0xF900, 0xFAFF),
    (0x20000, 0x2FFFD),
    (0x30000, 0x3FFFD),
)


def parse_ranges(path: Path) -> list[tuple[int, int]]:
    """Reads explicit W/F rows and the default-wide unassigned blocks."""
    ranges = list(DEFAULT_WIDE)
    for raw_line in path.read_text(encoding="utf-8").splitlines():
        line = raw_line.split("#", 1)[0].strip()
        if not line:
            continue
        code_range, width = (part.strip() for part in line.split(";", 1))
        if width not in {"W", "F"}:
            continue
        if ".." in code_range:
            first, last = code_range.split("..", 1)
        else:
            first = last = code_range
        ranges.append((int(first, 16), int(last, 16)))
    return ranges


def merge_ranges(ranges: list[tuple[int, int]]) -> list[tuple[int, int]]:
    """Merges sorted overlapping and adjacent inclusive ranges."""
    merged: list[tuple[int, int]] = []
    for first, last in sorted(ranges):
        if not merged or first > merged[-1][1] + 1:
            merged.append((first, last))
        else:
            merged[-1] = (merged[-1][0], max(merged[-1][1], last))
    return merged


def format_literal(ranges: list[tuple[int, int]]) -> str:
    """Formats eight hexadecimal integers per line for the committed Java array."""
    values = [value for pair in ranges for value in pair]
    lines = []
    for offset in range(0, len(values), 8):
        part = ", ".join(f"0x{value:X}" for value in values[offset:offset + 8])
        lines.append(f"        {part},")
    return "\n".join(lines)


def main() -> None:
    """Parses arguments and writes the range count and Java literal to standard output."""
    parser = argparse.ArgumentParser()
    parser.add_argument("input", type=Path, help="local EastAsianWidth.txt path")
    args = parser.parse_args()
    ranges = merge_ranges(parse_ranges(args.input))
    print(f"// {len(ranges)} inclusive ranges ({len(ranges) * 2} ints)")
    print(format_literal(ranges))


if __name__ == "__main__":
    main()
