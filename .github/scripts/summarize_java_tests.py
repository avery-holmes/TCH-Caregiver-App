"""Summarize Surefire counts without copying request bodies or system properties."""

import os
import argparse
from pathlib import Path
import xml.etree.ElementTree as ET


def summarize(directory, title="Java tests"):
    reports = sorted(directory.glob("TEST-*.xml"))
    if not reports:
        return f"### {title}\n\nNo Surefire XML reports were produced. Inspect the Maven step.\n"
    lines = [f"### {title}", "", "| Suite | Tests | Failures | Errors | Skipped |", "| --- | ---: | ---: | ---: | ---: |"]
    totals = [0, 0, 0, 0]
    for report in reports:
        suite = ET.parse(report).getroot()
        counts = [int(suite.get(key, "0")) for key in ("tests", "failures", "errors", "skipped")]
        totals = [total + count for total, count in zip(totals, counts)]
        name = suite.get("name", report.stem).replace("|", "\\|")
        lines.append("| " + name + " | " + " | ".join(map(str, counts)) + " |")
    lines.append("| **Total** | " + " | ".join(map(str, totals)) + " |")
    return "\n".join(lines) + "\n"


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--directory", type=Path, default=Path("server/target/surefire-reports"))
    parser.add_argument("--title", default="Java tests")
    args = parser.parse_args()
    result = summarize(args.directory, args.title)
    print(result)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as output:
            output.write(result)
