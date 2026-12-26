"""회차별 result.json을 results/로 옮기고 전과 후를 나란히 적은 요약을 만든다.

사용법: collect.py <이름 앞에 붙일 말|-> <회차 폴더> ...
예: collect.py interrupt- <폴더> ... 는 interrupt-before-1.json과 interrupt-summary.json을 만든다.
"""
import json
import os
import statistics
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
RESULTS = os.path.join(HERE, "..", "results")
STATE = os.path.expanduser("~/.local/state/experiments/notification-dispatch-claim")
SCENARIOS = ("trickle", "burst", "freeze", "kill")
PREFIX = "" if sys.argv[1] == "-" else sys.argv[1]


def read(path):
    with open(path) as handle:
        return json.load(handle)


def write(name, value):
    with open(os.path.join(RESULTS, PREFIX + name), "w") as handle:
        json.dump(value, handle, ensure_ascii=False, indent=1)
        handle.write("\n")


def commit(variant, folder):
    """회차가 쓴 jar의 커밋. 회차가 시작된 뒤에 jar를 다시 만들었으면 어느 커밋을 쟀는지 알 수 없어 멈춘다."""
    started = time.mktime(time.strptime(f"{time.localtime(os.path.getmtime(folder)).tm_year}{folder.rsplit('-', 1)[1]}", "%Y%m%d%H%M%S"))
    for name in ("commit", "service.jar", "worker.jar"):
        if os.path.getmtime(f"{STATE}/jars/{variant}/{name}") > started:
            raise SystemExit(f"{folder}: {variant}/{name}이 회차보다 뒤에 만들어졌다")
    with open(f"{STATE}/jars/{variant}/commit") as handle:
        return handle.read().strip()


def publishing(interrupted):
    """끊은 순간에 발행 중인 outbox가 있었는지."""
    return "PUBLISHING" in interrupted["outbox"]


def between_ticks(interrupted):
    """끊은 순간이 발행 주기 사이였는지. 발행을 마친 outbox와 기다리는 outbox만 있다."""
    outbox = interrupted["outbox"]
    return not publishing(interrupted) and "PUBLISHED" in outbox and "PENDING" in outbox


def row(result):
    """한 회차의 한 시나리오에서 표에 쓰는 값"""
    unfinished = {status: count for status, count in result["status"].items() if status != "SENT"}
    return {
        "not_ready": result["dispatch_results"].get("not_ready", 0),
        "not_saved": result["not_saved"],
        "never_sent": result["never_sent"],
        "not_sent_status": unfinished,
        "dispatch_dlt": result["dispatch_dlt"],
        **({"requested_dlt": result["requested_dlt"], "publish_tick_failures": result["publish_tick_failures"]} if "requested_dlt" in result else {}),
        **({
            "rounds_interrupted_while_publishing": sum(map(publishing, result["interrupted"])),
            "rounds_interrupted_between_ticks": sum(map(between_ticks, result["interrupted"])),
        } if "interrupted" in result else {}),
        "sent_twice_or_more": result["sent_twice_or_more"],
        "p50": result["delay_seconds"]["p50"],
        "p99": result["delay_seconds"]["p99"],
        **({"seconds_to_last_send": result["seconds_to_last_send"]} if "seconds_to_last_send" in result else {}),
        **({"findAndModify_per_notification": result["db_per_notification"]["findAndModify"]} if "db_per_notification" in result else {}),
    }


runs = {}
for folder in sys.argv[2:]:
    report = read(os.path.join(folder, "result.json"))
    folder = os.path.normpath(folder)
    report["commit"] = commit(report["variant"], folder)
    report["folder"] = os.path.basename(folder)
    write(f"{report['variant']}-{report['run']}.json", report)
    runs[(report["variant"], report["run"])] = report

summary = {}
for scenario in SCENARIOS:
    if any(scenario not in report for report in runs.values()):
        continue
    summary[scenario] = {"total": next(iter(runs.values()))[scenario]["total"]}
    for variant in ("before", "after"):
        rows = [row(runs[key][scenario]) for key in sorted(runs) if key[0] == variant]
        summary[scenario][variant] = {
            name: [each[name] for each in rows] if name == "not_sent_status" else {
                "runs": [each[name] for each in rows],
                "median": statistics.median(each[name] for each in rows),
            }
            for name in rows[0]
        }
write("summary.json", summary)
