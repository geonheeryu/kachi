"""measure.py가 남긴 원본에서 글을 뺀 집계(results.csv)와 README의 표에 쓰는 값을 내는 도구.

사용: python3 -I summarize.py [집계만 다시 읽기: --from-csv]
"""
import csv
import json
import math
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
STATE = os.path.expanduser("~/.local/state/experiments/summary-token-budget")
RESULTS = os.path.join(HERE, "results.csv")
FIELDS = ("name", "label", "articles", "held_out", "hangul", "target", "context", "true_tokens", "system_chars",
          "user_chars", "max_tokens", "status", "prompt_tokens", "completion_tokens", "finish", "seconds", "load",
          "cached_tokens")
SOURCES = ("probe", "chars", "time", "parallel", "overflow")
SLOW_AFTER, OUTPUT, MARGIN = 120, 1024, 0.2


def collect():
    rows = []
    for name in SOURCES:
        path = f"{STATE}/{name}.jsonl"
        for line in open(path) if os.path.exists(path) else []:
            row = json.loads(line)
            if "status" not in row:
                continue
            usage = row.get("usage") or {}
            row.update(name=name, prompt_tokens=usage.get("prompt_tokens"), completion_tokens=usage.get("completion_tokens"),
                       cached_tokens=(usage.get("prompt_tokens_details") or {}).get("cached_tokens"))
            rows.append({field: row.get(field) for field in FIELDS})
    missing = [name for name in SOURCES if not any(row["name"] == name for row in rows)]
    if missing:
        sys.exit(f"{STATE}에 읽을 원본이 없음: {', '.join(missing)}. 커밋한 집계로 표를 내려면 --from-csv를 붙임")
    with open(RESULTS, "w", newline="") as out:
        writer = csv.DictWriter(out, FIELDS, lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)


def number(row, field):
    if not row[field]:
        return None
    value = float(row[field])
    return int(value) if value.is_integer() and field not in ("seconds", "load", "hangul") else value


def read():
    rows = list(csv.DictReader(open(RESULTS)))
    for row in rows:
        for field in ("articles", "target", "context", "true_tokens", "system_chars", "user_chars", "prompt_tokens",
                      "completion_tokens", "seconds", "load", "hangul", "cached_tokens"):
            row[field] = number(row, field)
        row["held_out"] = row["held_out"] == "True"
    return rows


def main():
    if "--from-csv" not in sys.argv:
        collect()
    rows = read()
    probe = [r for r in rows if r["name"] == "probe"]
    overhead = {r["prompt_tokens"] - 2 for r in probe if r["label"] == "one-char"}
    # 사용자 메시지가 글자 하나(1 token)인 요청에서 그 token을 뺀 값
    fixed = {r["prompt_tokens"] - 1 for r in probe if r["label"] == "system-only"}
    print("요청", len(rows), "| 200이 아닌 응답", sum(r["status"] != "200" for r in rows),
          "| usage 없는 응답", sum(r["prompt_tokens"] is None or r["completion_tokens"] is None for r in rows))
    print("고정 오버헤드", overhead, "| system prompt를 더한 고정분", fixed)
    print("max_tokens 1의 finish_reason", [r["finish"] for r in probe if r["label"] == "max-tokens-1"],
          "| 끝까지 낸 응답", [r["finish"] for r in probe if r["label"] == "full"])
    pairs = {}
    for r in probe:
        if r["label"].startswith("repeat-"):
            pairs.setdefault(r["label"][:-2], []).append(r["prompt_tokens"])
    print("같은 요청 두 번의 prompt_tokens", list(pairs.values()))

    base = min(fixed)
    ratios = [dict(r, ratio=(r["prompt_tokens"] - base) / r["user_chars"],
                   whole=r["prompt_tokens"] / (r["system_chars"] + r["user_chars"])) for r in rows if r["name"] == "chars"]
    print("\n| 표본 | 요청 수 | 최소 | 중앙값 | 최대 |\n| --- | --- | --- | --- | --- |")
    for label in dict.fromkeys(r["label"] for r in ratios):
        values = sorted(r["ratio"] for r in ratios if r["label"] == label)
        print(f"| {label} | {len(values)} | {values[0]:.3f} | {values[len(values) // 2]:.3f} | {values[-1]:.3f} |")
    used, held = [r for r in ratios if not r["held_out"]], [r for r in ratios if r["held_out"]]
    low, high = min(r["ratio"] for r in used), max(r["ratio"] for r in used)
    lower, upper = math.floor(low * (1 - MARGIN) * 1000) / 1000, math.ceil(high * (1 + MARGIN) * 1000) / 1000
    print(f"계수를 정한 표본 {len(used)}건 최소 {low:.4f} 최대 {high:.4f} -> 하한 {lower} 상한 {upper}")
    outside = [r for r in held if not lower <= r["ratio"] <= upper]
    print(f"따로 둔 표본 {len(held)}건 최소 {min(r['ratio'] for r in held):.4f} 최대 {max(r['ratio'] for r in held):.4f}"
          f" 범위 밖 {len(outside)}건")
    print(f"system prompt까지 더한 글자당 token 최소 {min(r['whole'] for r in ratios):.4f} 최대 {max(r['whole'] for r in ratios):.4f}")

    print("\n| 입력 크기 | 응답 시간(초) | 가장 긴 것 | 출력 token | load |\n| --- | --- | --- | --- | --- |")
    budget, passing = None, True
    for target in (4096, 8192, 16384):
        # 앞 요청의 기사까지 프롬프트 캐시로 읽은 요청은 시간의 근거로 쓰지 않음
        group = [r for r in rows if r["name"] == "time" and r["target"] == target and (r["cached_tokens"] or 0) <= base]
        if not group:
            continue
        slowest = max(r["seconds"] for r in group)
        passing = passing and len(group) == 5 and all(r["status"] == "200" for r in group) and slowest <= SLOW_AFTER
        budget = target if passing else budget
        print(f"| {target} | {', '.join(str(r['seconds']) for r in group)} | {slowest} "
              f"| {min(r['completion_tokens'] for r in group):.0f}~{max(r['completion_tokens'] for r in group):.0f} "
              f"| {min(r['load'] for r in group)}~{max(r['load'] for r in group)} |")
    if budget:
        need = budget + OUTPUT + max(overhead)
        print("max-input-tokens", budget, "| 필요한 컨텍스트", need, "->", next(c for c in (8192, 16384, 32768) if c >= need))
    both = [r for r in rows if r["name"] == "parallel"]
    if both:
        print("함께 보낸 요청", [r["seconds"] for r in both],
              "-> 동시 처리", 2 if len(both) == 4 and all(r["seconds"] <= SLOW_AFTER for r in both) else 1)

    print("\n| 컨텍스트 | 넣은 token | status | 보고된 prompt_tokens | 하한 | 잘림 의심 |\n| --- | --- | --- | --- | --- | --- |")
    for r in rows:
        if r["name"] == "overflow" and r["true_tokens"]:
            floor = math.floor((r["system_chars"] + r["user_chars"]) * lower)
            suspected = "" if r["prompt_tokens"] is None else r["prompt_tokens"] < floor
            print(f"| {r['context']} | {r['true_tokens']} | {r['status']} | {r['prompt_tokens']} | {floor} | {suspected} |")


main()
