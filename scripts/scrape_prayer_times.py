#!/usr/bin/env python3
"""Collect the public Amozhgary monthly prayer tables into app-ready JSON."""
import argparse
import calendar
from concurrent.futures import ThreadPoolExecutor
from datetime import date, datetime, timezone
import html
import json
from pathlib import Path
import re
import subprocess
from urllib.parse import unquote

BASE = "https://amozhgary.tv"
OUTPUT = Path(__file__).resolve().parents[1] / "data" / "prayer-times.json"
TIMES = ("fajr", "sunrise", "dhuhr", "asr", "maghrib", "isha")
ROW = re.compile(r"<tr\b(?:(?!<tr\b).)*?</tr>", re.S)
CELL = re.compile(r"<td\b[^>]*>(.*?)</td>", re.S)
CITY = re.compile(r'<a\b[^>]*href="(/bang/[^"?]+)\?month=\d+"[^>]*>([^<]+)</a>')


def fetch(path):
    return subprocess.run(
        ["curl", "--fail", "--silent", "--show-error", "--location",
         "--retry", "2", "--max-time", "20", BASE + path],
        check=True, capture_output=True, encoding="utf-8",
    ).stdout


def clean(value):
    return html.unescape(re.sub(r"<[^>]*>", "", value)).strip()


def collect_month(task):
    path, month = task
    source = f"{path}?month={month}"
    rows = []
    extras = []
    page = fetch(source)
    page_rows = ROW.findall(page)
    # React streams some cells separately and identifies their insertion points.
    streamed_cells = dict(re.findall(
        r'<div hidden id="S:([0-9a-f]+)">(<span\b.*?</span>|<br/>)</div>', page, re.S
    ))
    for fragment in page_rows:
        segment = re.match(r'<tr id="S:([\da-f]+)">', fragment)
        if segment:
            streamed_cells[segment[1]] = fragment[segment.end():-len("</tr>")]
    for fragment in page_rows:
        if fragment.startswith('<tr id="S:'):
            continue
        fragment = re.sub(
            r'<template id="P:([\da-f]+)"></template>',
            lambda match: streamed_cells.get(match[1], ""),
            fragment,
        )
        cells = CELL.findall(fragment)
        if not cells or (len(cells) == 1 and "colspan=" in fragment.lower()):
            continue
        if len(cells) != 9:
            raise ValueError(f"{source}: expected nine cells, found {len(cells)}")
        weekday = re.search(r"<span\b[^>]*>(.*?)</span>", cells[0], re.S)
        gregorian, hijri, *raw = map(clean, cells[1:])
        day, _, year = gregorian.split(" - ")
        day, year = int(day), int(year)
        converted = {}
        for index, (key, value) in enumerate(zip(TIMES, raw)):
            if not re.fullmatch(r"(0[1-9]|1[0-2]):[0-5][0-9]", value):
                raise ValueError(f"{source}: invalid {key} value {value!r}")
            hour, minute = map(int, value.split(":"))
            if index >= 3 and hour < 12:
                hour += 12
            converted[key] = f"{hour:02}:{minute:02}"
        row = {"source_date": gregorian, "hijri_date": hijri,
               "weekday": clean(weekday[1]) if weekday else None, "times": converted,
               "source_times": dict(zip(TIMES, raw))}
        if list(converted.values()) != sorted(converted.values()):
            row["source_issue"] = "times_out_of_order"
        try:
            row["date"] = date(year, month, day).isoformat()
        except ValueError:
            extras.append(row)
        else:
            rows.append(row)
    if not rows:
        raise ValueError(f"{source}: no timetable rows")
    year = int(rows[0]["date"][:4])
    expected = [date(year, month, day).isoformat()
                for day in range(1, calendar.monthrange(year, month)[1] + 1)]
    rows.sort(key=lambda row: row["date"])
    if [row["date"] for row in rows] != expected:
        raise ValueError(f"{source}: missing, duplicate, or unordered dates")
    return path, {"month": month, "source_url": BASE + source,
                  "days": rows, "extra_source_rows": extras}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--city", help="Published city ID, for example Erbil")
    parser.add_argument("--month", type=int, choices=range(1, 13), action="append")
    parser.add_argument("--output", type=Path, default=OUTPUT)
    args = parser.parse_args()
    cities = {html.unescape(path): name for path, name in CITY.findall(fetch("/bang/Erbil"))}
    if not cities or "/bang/Erbil" not in cities:
        raise ValueError("Missing city directory")
    if args.city:
        cities = {path: name for path, name in cities.items()
                  if unquote(path.removeprefix("/bang/")) == args.city}
        if not cities:
            parser.error("city is not published in the source directory")
    schedules = {path: [] for path in cities}
    jobs = [(path, month) for path in cities for month in (args.month or range(1, 13))]
    failures = []
    with ThreadPoolExecutor(max_workers=4) as pool:
        pending = {job: pool.submit(collect_month, job) for job in jobs}
        for job, future in pending.items():
            try:
                path, month = future.result()
            except (ValueError, subprocess.CalledProcessError) as error:
                failures.append(f"{job}: {error}")
            else:
                schedules[path].append(month)
    if failures:
        raise SystemExit("\n".join(failures))
    result = {
        "source_url": BASE + "/bang",
        "retrieved_at": datetime.now(timezone.utc).isoformat(),
        "timezone": "Asia/Baghdad",
        "cities": [
            {"id": unquote(path.removeprefix("/bang/")), "name_ckb": clean(name),
             "source_url": BASE + path, "months": schedules[path]}
            for path, name in cities.items()
        ],
    }
    args.output.parent.mkdir(parents=True, exist_ok=True)
    temporary = args.output.with_suffix(".tmp")
    temporary.write_text(json.dumps(result, ensure_ascii=False, separators=(",", ":")) + "\n",
                         encoding="utf-8")
    temporary.replace(args.output)
    print(f"Saved {len(cities)} cities and {len(jobs)} monthly tables to {args.output}")


if __name__ == "__main__":
    main()
