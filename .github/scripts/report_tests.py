"""Summarize Gradle and Playwright JUnit reports for the PR check."""

import os
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


def main(suite, directory):
    cases = [case for path in sorted(Path(directory).glob("*.xml"))
             for case in ET.parse(path).iter("testcase")]
    failed = []
    skipped = []
    mysql_total = mysql_passed = live_skipped = 0
    for case in cases:
        group = case.get("classname", "")
        name = f"{group} / {case.get('name')}"
        mysql = group == "com.busanfit.place.ingest.PlaceImportMySqlTest"
        mysql_total += mysql
        if case.find("skipped") is not None:
            skipped.append(name)
            live_skipped += group.endswith(("DiagnosisLiveTest", "TmapClientLiveTest"))
        elif case.find("failure") is not None or case.find("error") is not None:
            failed.append(name)
        else:
            mysql_passed += mysql

    passed = len(cases) - len(skipped) - len(failed)
    lines = [f"PR head `{os.environ['PR_HEAD_SHA']}` · tested merge `{os.environ['GITHUB_SHA']}`",
             f"Passed {passed} · Failed {len(failed)} · Skipped {len(skipped)}"]
    if suite == "server":
        lines.append(f"MySQL passed {mysql_passed}/{mysql_total} · Live API skipped {live_skipped}")
    lines.extend(f"- Failed — {name}" for name in failed)
    lines.extend(f"- Skipped — {name}" for name in skipped)
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as summary:
        print("\n\n".join(lines), file=summary)
    if not cases:
        sys.exit("No test results found")
    if suite == "server" and (not mysql_total or mysql_total != mysql_passed):
        sys.exit("PlaceImportMySqlTest must run in full and pass on MySQL")
    if failed or (suite == "web" and skipped):
        sys.exit("Required tests did not pass")


if __name__ == "__main__":
    main(*sys.argv[1:])
