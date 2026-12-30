"""story 요약 요청의 token 수와 응답 시간을 Ollama에 직접 재는 도구.

사용: python3 -I measure.py <probe|chars|time|prepare|overflow|parallel> [입력 token]
원본 응답은 STATE에 JSON Lines로 쌓고, summarize.py가 그 파일을 읽는다.
"""
import concurrent.futures
import hashlib
import json
import os
import random
import re
import sys
import time
import urllib.error
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "..", ".."))
STATE = os.path.expanduser("~/.local/state/experiments/summary-token-budget")
GOLDSET = os.environ.get("GOLDSET", os.path.expanduser(
    "~/Study/my-project/kachi/experiments/story-goldset/generated/news.jsonl"))
FINNHUB = os.path.expanduser("~/.local/state/experiments/finnhub-company-news")
BASE = os.environ.get("OLLAMA_BASE", "http://127.0.0.1:11434")
MODEL = "qwen3.5:9b"
PROMPT = os.path.join(ROOT, "ai-service/src/main/kotlin/me/rgunny/kachi/ai/domain/llm/StorySummaryPrompt.kt")
MAX_TOKENS = 1024
TITLE, EXCERPT, SOURCE = 200, 500, 50


def system_prompt():
    text = re.search(r'val system: String = """\n(.*?)\n\s*"""\.trimIndent', open(PROMPT).read(), re.S).group(1)
    return "\n".join(line[8:] for line in text.split("\n"))


def hangul(text):
    return sum("\uac00" <= c <= "\ud7a3" for c in text) / max(1, len(text))


def held_out(key):
    return hashlib.sha256(key.encode()).digest()[0] < 77


def length(text):
    """Kotlin String.length와 같은 UTF-16 단위의 글자 수."""
    return len(text.encode("utf-16-le")) // 2


def articles():
    found = []
    for line in open(GOLDSET):
        row = json.loads(line)
        if row["excerpt"].strip() and row["excerpt"].strip() != row["title"].strip():
            found.append(dict(key=row["newsId"], source=row["source"], title=row["title"],
                              excerpt=row["excerpt"], at=row["collectedAt"]))
    for symbol in ("AAPL", "MSFT", "NVDA", "PLTR", "TSLA"):
        rows = json.load(open(f"{FINNHUB}/news-{symbol}.json"))
        for row in rows if isinstance(rows, list) else []:
            if row.get("headline", "").strip() and row.get("summary", "").strip():
                at = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(row["datetime"]))
                found.append(dict(key=f"finnhub-{row['id']}", source="FINNHUB", title=row["headline"].strip(),
                                  excerpt=row["summary"].strip()[:1000], at=at))
    unique = {a["key"]: a for a in found}
    return sorted(unique.values(), key=lambda a: hashlib.sha256(a["key"].encode()).hexdigest())


def kind(article):
    if article["source"] == "FINNHUB":
        return "finnhub"
    return "korean" if hangul(article["title"] + article["excerpt"]) >= 0.05 else "english"


def user_message(chosen, previous=None, keyword="nvidia"):
    return json.dumps({
        "storyKeywords": [keyword],
        "previousSummary": previous,
        "articles": [dict(source=a["source"][:SOURCE], title=a["title"][:TITLE], excerpt=a["excerpt"][:EXCERPT],
                          publishedAt=a["at"]) for a in chosen]
    }, ensure_ascii=False, separators=(",", ":"))


def call(system, user, max_tokens=1):
    body = dict(model=MODEL, messages=[dict(role="system", content=system), dict(role="user", content=user)],
                temperature=0.2, max_tokens=max_tokens, response_format=dict(type="json_object"),
                reasoning_effort="none")
    request = urllib.request.Request(BASE + "/v1/chat/completions", json.dumps(body).encode(),
                                     {"Content-Type": "application/json"})
    began = time.time()
    try:
        with urllib.request.urlopen(request, timeout=900) as response:
            status, answer = response.status, json.load(response)
    except urllib.error.HTTPError as error:
        status, answer = error.code, dict(error=error.read().decode(errors="replace")[:500])
    seconds = round(time.time() - began, 2)
    choice = (answer.get("choices") or [{}])[0]
    return dict(status=status, seconds=seconds, usage=answer.get("usage"), finish=choice.get("finish_reason"),
                content=(choice.get("message") or {}).get("content"), error=answer.get("error"),
                system_chars=length(system), user_chars=length(user), max_tokens=max_tokens,
                load=round(os.getloadavg()[0], 1))


def running():
    with urllib.request.urlopen(BASE + "/api/ps", timeout=10) as response:
        return [{k: m.get(k) for k in ("name", "digest", "size", "size_vram", "context_length")}
                for m in json.load(response)["models"]]


def record(name, row):
    os.makedirs(STATE, exist_ok=True)
    with open(f"{STATE}/{name}.jsonl", "a") as out:
        out.write(json.dumps(row, ensure_ascii=False) + "\n")
    usage = row.get("usage") or {}
    print(name, row.get("label"), row.get("status"), usage.get("prompt_tokens"), usage.get("completion_tokens"),
          row.get("finish"), row.get("seconds"), "load", row.get("load"), row.get("error") or "", flush=True)


def sized(target, seed, overhead, pool):
    """프롬프트가 고정 오버헤드를 빼고 target token의 98~100%가 되는 사용자 메시지."""
    order = random.Random(seed).sample(pool, len(pool)) * 4
    system, low, high, best = system_prompt(), 1, len(order), None
    count = max(1, target // 150)
    for _ in range(14):
        tokens = call(system, user_message(order[:count]))["usage"]["prompt_tokens"] - overhead
        if tokens <= target:
            best, low = count, count + 1
            if tokens >= target * 0.98:
                return user_message(order[:count]), tokens
        else:
            high = count - 1
        guess = max(1, count * target // tokens)
        count = min(high, max(low, guess))
        if low > high:
            break
    return user_message(order[:best]), None


def overhead_tokens():
    return call(".", ".")["usage"]["prompt_tokens"] - 2


def probe():
    system = system_prompt()
    some = articles()[:40]
    for index in range(3):
        record("probe", dict(label="one-char", **call(".", ".")))
        record("probe", dict(label="system-only", **call(system, ".")))
        record("probe", dict(label="max-tokens-1", **call(system, user_message(some[index:index + 3]))))
        record("probe", dict(label="full", **call(system, user_message(some[index * 3:index * 3 + 3]), MAX_TOKENS)))
    for index in range(5):
        message = user_message(some[20 + index:23 + index])
        for turn in (1, 2):
            record("probe", dict(label=f"repeat-{index}-{turn}", **call(system, message)))
    record("probe", dict(label="server", running=running()))


def single_chars(held):
    """기사 한 건짜리 요청을 보냄. held는 계수를 정하는 데 쓰지 않는 기사만 고른다는 뜻."""
    system, everything = system_prompt(), articles()
    for name, count in (("korean", 140), ("english", 60), ("finnhub", 60)):
        for a in [x for x in everything if kind(x) == name and held_out(x["key"]) == held][:count]:
            row = call(system, user_message([a]))
            record("chars", dict(label=f"1-{name}", articles=1, held_out=held,
                                 hangul=round(hangul(a["title"] + a["excerpt"]), 3), **row))


def chars():
    single_chars(held=True)
    single_chars(held=False)
    system, everything = system_prompt(), articles()
    pools = dict(mixed=[a for a in everything if kind(a) != "finnhub"],
                 finnhub=[a for a in everything if kind(a) == "finnhub"])
    for name, sizes in (("mixed", (5, 10, 20)), ("finnhub", (20,))):
        for size in sizes:
            for seed in range(1, 11):
                chosen = random.Random(f"{name}-{size}-{seed}").sample(pools[name], size)
                row = call(system, user_message(chosen))
                record("chars", dict(label=f"{size}-{name}", articles=size, held_out=seed > 7,
                                     hangul=round(hangul("".join(a["title"] + a["excerpt"] for a in chosen)), 3), **row))


def timing():
    overhead, pool = overhead_tokens(), [a for a in articles() if kind(a) != "finnhub"]
    for target in (4096, 8192, 16384):
        for seed in range(1, 6):
            message, tokens = sized(target, seed, overhead, pool)
            # 첫 키워드를 요청마다 다르게 바꿔 앞서 보낸 요청의 프롬프트 캐시를 쓰지 못하게 함
            message = message.replace('"nvidia"', f'"time{target}-{seed}"', 1)
            record("time", dict(label=f"{target}-{seed}", target=target, tokens=tokens,
                                **call(system_prompt(), message, MAX_TOKENS)))
    record("time", dict(label="server", running=running()))


def overflow():
    """STATE/sized-*.json에 적어 둔 입력을 컨텍스트가 더 작은 서버에 보냄."""
    record("overflow", dict(label="warm", **call(".", ".")))
    context = running()[0]["context_length"]
    for size, message in json.load(open(f"{STATE}/sized.json")).items():
        record("overflow", dict(label=f"context-{context}-input-{size}", context=context, true_tokens=int(size),
                                **call(system_prompt(), message, 64)))
    record("overflow", dict(label="server", running=running()))


def prepare():
    """컨텍스트가 넉넉한 서버에서 크기를 아는 입력을 만들어 둠."""
    overhead, pool = overhead_tokens(), [a for a in articles() if kind(a) != "finnhub"]
    made = {}
    for target in (4500, 6100, 8200, 12300, 16400):
        message, tokens = sized(target, 100 + target, overhead, pool)
        made[str(call(system_prompt(), message)["usage"]["prompt_tokens"])] = message
    json.dump(made, open(f"{STATE}/sized.json", "w"), ensure_ascii=False)
    print({size: length(message) for size, message in made.items()})


def parallel():
    target = int(sys.argv[2])
    overhead, pool = overhead_tokens(), [a for a in articles() if kind(a) != "finnhub"]
    messages = [sized(target, 200 + index, overhead, pool)[0] for index in range(4)]
    messages = [m.replace('"nvidia"', f'"parallel{index}"', 1) for index, m in enumerate(messages)]
    for round_ in (0, 2):
        with concurrent.futures.ThreadPoolExecutor(2) as pool_:
            for row in pool_.map(lambda m: call(system_prompt(), m, MAX_TOKENS), messages[round_:round_ + 2]):
                record("parallel", dict(label=f"{target}-2", target=target, **row))


if __name__ == "__main__":
    dict(probe=probe, chars=chars, time=timing, prepare=prepare, overflow=overflow, parallel=parallel)[sys.argv[1]]()
