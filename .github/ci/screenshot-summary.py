#!/usr/bin/env python3
"""Turn Roborazzi's compare results into a GitHub job summary and annotations.

Usage: screenshot-summary.py <results-summary.json> <base-recorded: true|false>
"""
import json
import os
import sys

summary_path, base_ok = sys.argv[1], sys.argv[2] == "true"
with open(summary_path) as f:
    data = json.load(f)

def name(result):
    path = result.get("golden_file_path") or result.get("actual_file_path") or "?"
    return path.split("outputs/roborazzi/", 1)[-1]

changed = [r for r in data["results"] if r["type"] == "changed"]
added = [r for r in data["results"] if r["type"] == "added"]
total = data["summary"]["total"]

lines = ["## Screenshots vs base branch", ""]
if not base_ok:
    lines.append("The base branch could not render its screenshots, so every screenshot counts as new.")
    lines.append("")
if not changed and not added:
    lines.append(f"All {total} screenshots match the base branch.")
else:
    lines.append(f"{len(changed)} changed and {len(added)} new out of {total}. "
                 "Download the **screenshots** artifact: each `*_compare.png` shows base, diff and this branch side by side.")
    lines.append("")
    lines.append("| Screenshot | Result | Pixels changed |")
    lines.append("|---|---|---|")
    for r in changed:
        lines.append(f"| `{name(r)}` | changed | {r.get('diff_percentage', 0) * 100:.2f} % |")
    for r in added:
        lines.append(f"| `{name(r)}` | new | |")

with open(os.environ.get("GITHUB_STEP_SUMMARY", "/dev/stdout"), "a") as out:
    out.write("\n".join(lines) + "\n")

if changed:
    print(f"::warning title=Screenshots changed::{len(changed)} screenshot(s) differ from the base branch. "
          "Check the screenshots artifact to confirm the change is intended.")
