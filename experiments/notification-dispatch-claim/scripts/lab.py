"""한 버전의 service 1대와 worker 5대를 띄워 네 시나리오를 재는 실험 실행기.

사용법: lab.py <before|after> <run 번호> [시나리오 ...]
"""
import collections
import json
import os
import random
import re
import signal
import statistics
import subprocess
import sys
import time
import urllib.request
import uuid

HERE = os.path.dirname(os.path.abspath(__file__))
STATE = os.path.expanduser("~/.local/state/experiments/notification-dispatch-claim")
JAVA = os.environ.get("LAB_JAVA", "java")
MONGO, KAFKA = "dispatch-claim-lab-mongo-1", "dispatch-claim-lab-kafka-1"
BROKER = "localhost:29092"
STUB_PORT = 28099
WORKERS = 5
VENDOR_DELAY = "0.02"

variant, run = sys.argv[1], sys.argv[2]
RUN = f"{variant}{run}"
OUT = f"{STATE}/runs/{RUN}-{time.strftime('%m%d%H%M%S')}"
DB = f"lab_{RUN}_{time.strftime('%H%M%S')}"
TOPIC = DB
SENDS = f"{OUT}/sends.jsonl"
rng = random.Random(int(run))
procs = {}


def log(*args):
    print(time.strftime("%H:%M:%S"), RUN, *args, flush=True)


def sh(*args, inp=None, check=True):
    result = subprocess.run(args, input=inp, text=True, capture_output=True)
    if check and result.returncode:
        raise RuntimeError(f"{args[:5]} {result.stderr[-500:]}")
    return result.stdout


def mongo(js):
    return sh("docker", "exec", MONGO, "mongosh", "--quiet", "--port", "28017", DB, "--eval", js)


def start(kind, index):
    port = (28200 if kind == "service" else 28300) + index
    args = [
        f"--server.port={port}",
        f"--spring.mongodb.uri=mongodb://localhost:28017/{DB}?replicaSet=rs0",
        "--spring.data.redis.port=26379",
        f"--spring.kafka.bootstrap-servers={BROKER}",
        "--spring.profiles.active=local",
        f"--kachi.notification.dispatch.topic={TOPIC}.dispatch",
    ]
    if kind == "service":
        args += [
            f"--kachi.notification.request.topic={TOPIC}.requested",
            f"--kachi.notification.request.group-id={TOPIC}-service",
            f"--kachi.notification.request.dlt.topic={TOPIC}.requested.dlt",
            f"--kachi.notification.outbox.publisher-id=svc-{uuid.uuid4()}",
        ]
    else:
        args += [
            f"--kachi.notification.dispatch.group-id={TOPIC}-worker",
            f"--kachi.notification.dispatch.dlt.topic={TOPIC}.dispatch.dlt",
            f"--kachi.notification.dispatch.dlt.group-id={TOPIC}-worker-dlt",
            f"--kachi.notification.worker.worker-id=w-{index}-{uuid.uuid4()}",
            f"--kachi.notification.recipient.user-service.base-url=http://127.0.0.1:{STUB_PORT}",
            "--kachi.notification.sender.slack.enabled=false",
            "--kachi.notification.sender.discord.enabled=false",
            f"--kachi.notification.sender.telegram.base-url=http://127.0.0.1:{STUB_PORT}",
            "--kachi.notification.sender.telegram.bot-token=dummy",
        ]
    out = open(f"{OUT}/{kind}-{index}.log", "a")
    env = {"PATH": os.environ["PATH"], "HOME": os.environ["HOME"]}
    jar = f"{STATE}/jars/{variant}/{kind}.jar"
    procs[(kind, index)] = (subprocess.Popen([JAVA, "-Xmx384m", "-jar", jar] + args, stdout=out, stderr=out, env=env, cwd=OUT), port)


def healthy(key, limit=90):
    process, port = procs[key]
    end = time.time() + limit
    while time.time() < end:
        if process.poll() is not None:
            raise RuntimeError(f"{key} exited")
        try:
            if urllib.request.urlopen(f"http://localhost:{port}/actuator/health", timeout=2).status == 200:
                return
        except Exception:
            time.sleep(0.3)
    raise RuntimeError(f"{key} not healthy")


def produce(ids):
    """요청 id에 회차 이름을 붙인다. 접수의 중복 표시가 Redis에 24시간 남아, 같은 id를 다시 쓰면 중복으로 버려진다."""
    lines = "".join(
        f"{uuid.uuid4()}|" + json.dumps({"schemaVersion": 1, "requestId": f"{i}@{TOPIC}", "requester": "lab", "channel": "TELEGRAM", "recipientId": str(uuid.uuid4()), "message": i}) + "\n"
        for i in ids
    )
    producer.stdin.write(lines)
    producer.stdin.flush()


def sends(prefix):
    found = collections.defaultdict(list)
    for line in open(SENDS):
        row = json.loads(line)
        if row["id"].startswith(prefix):
            found[row["id"]].append(row["t"])
    return found


def rows(prefix):
    js = f"""JSON.stringify(db.notifications.find({{requestId:/^{prefix}/}},{{requestId:1,status:1,requestedAt:1}})
      .toArray().map(d=>[d.requestId.split("@")[0],d.status,d.requestedAt.getTime()/1000]))"""
    return {r[0]: (r[1], r[2]) for r in json.loads(mongo(js))}


def saved_count(prefix):
    return int(mongo(f"db.notifications.countDocuments({{requestId:/^{prefix}/}})"))


def wait_done(prefix, total, limit):
    """모두 끝나면 바로, 아니면 limit초까지 기다린다."""
    end = time.time() + limit
    while time.time() < end:
        current = rows(prefix)
        if len(current) == total and all(s in ("SENT", "DEAD", "SUPPRESSED", "OUTCOME_UNKNOWN") for s, _ in current.values()):
            return
        time.sleep(1)


def results():
    """발송 시도의 결과별 누계(worker 다섯 대의 합)."""
    total = collections.Counter()
    for (kind, _), (_, port) in procs.items():
        if kind != "worker":
            continue
        body = urllib.request.urlopen(f"http://localhost:{port}/actuator/prometheus").read().decode()
        for line in body.splitlines():
            if line.startswith("kachi_notification_dispatch_duration_seconds_count"):
                total[re.search(r'result="([^"]+)"', line).group(1)] += float(line.rsplit(" ", 1)[1])
    return total


def db_counters():
    return json.loads(mongo("""const s=db.serverStatus();JSON.stringify({insert:Number(s.opcounters.insert),update:Number(s.opcounters.update),
      findAndModify:Number(s.metrics.commands.findAndModify.total),committed:Number(s.transactions.totalCommitted),aborted:Number(s.transactions.totalAborted),
      writeConflicts:Number(s.metrics.operation.writeConflicts)})"""))


def dead_letters(topic, prefix):
    """DLT에 있는 메시지 가운데 요청 id가 prefix로 시작하는 것의 수. topic의 메시지를 다 읽지 못했으면 회차를 버린다."""
    name = f"{TOPIC}.{topic}.dlt"
    offsets = sh("docker", "exec", KAFKA, "/opt/kafka/bin/kafka-get-offsets.sh", "--bootstrap-server", BROKER, "--topic", name)
    total = sum(int(line.rsplit(":", 1)[1]) for line in offsets.splitlines())
    lines = sh("docker", "exec", KAFKA, "/opt/kafka/bin/kafka-console-consumer.sh", "--bootstrap-server", BROKER,
               "--topic", name, "--from-beginning", "--timeout-ms", "5000").splitlines()
    if len(lines) != total:
        raise RuntimeError(f"{name} {len(lines)}/{total}")
    return sum(1 for line in lines if f'"{prefix}' in line)


def percentile(values, q):
    return round(sorted(values)[min(len(values) - 1, int(len(values) * q))], 3)


def summarize(prefix, total, before):
    current, sent = rows(prefix), sends(prefix)
    delays = [min(times) - current[i][1] for i, times in sent.items() if i in current]
    after = results()
    return {
        "total": total,
        "status": dict(collections.Counter(s for s, _ in current.values())),
        "not_saved": total - len(current),
        "never_sent": sum(1 for i in current if i not in sent),
        "sent_twice_or_more": sum(1 for times in sent.values() if len(times) > 1),
        "dispatch_results": {k: int(v - before[k]) for k, v in after.items() if v - before[k]},
        "dispatch_dlt": dead_letters("dispatch", prefix),
        "requested_dlt": dead_letters("requested", prefix),
        "delay_seconds": {"p50": percentile(delays, 0.5), "p95": percentile(delays, 0.95), "p99": percentile(delays, 0.99), "max": round(max(delays), 3), "mean": round(statistics.mean(delays), 3)},
    }


def ids(prefix, count):
    return [f"{prefix}{i:05d}" for i in range(count)]


def trickle():
    """요약 하나가 채널 세 개로 나가는 모양. 세 건을 0.5초마다 넣는다."""
    base = results()
    names = ids("trickle-", 240)
    for i in range(0, len(names), 3):
        produce(names[i:i + 3])
        time.sleep(0.5)
    wait_done("trickle-", len(names), 30)
    result = summarize("trickle-", len(names), base)
    current = rows("trickle-")
    result["groups"] = len(names) // 3
    result["saved"] = len(current)
    return result


def burst():
    """1,000건을 한꺼번에 넣는다."""
    base, before = results(), db_counters()
    names = ids("burst-", 1000)
    produce(names)
    wait_done("burst-", len(names), 90)
    after = db_counters()
    result = summarize("burst-", len(names), base)
    times = [t for ts in sends("burst-").values() for t in ts]
    first = min(at for _, at in rows("burst-").values())
    result["seconds_to_last_send"] = round(max(times) - first, 2)
    result["db_per_notification"] = {k: round((after[k] - before[k]) / len(names), 2) for k in after}
    return result


def wait_saved(prefix, count, limit):
    """접수가 count건을 저장할 때까지 기다린다. 시간 안에 저장하지 못하면 회차를 버린다."""
    end = time.time() + limit
    while time.time() < end:
        if saved_count(prefix) >= count:
            return
    raise RuntimeError(f"{prefix} {saved_count(prefix)}/{count} saved in {limit}s")


def interrupted_at(prefix, stopped):
    """service를 끊은 순간(stopped)의 저장 수, outbox 상태별 수, 나간 수.

    저장과 outbox는 service만 바꾸므로 끊은 뒤에 읽어도 그 순간의 값이다. 발송은 worker가 이어서 하므로 끊은 시각까지의 것만 센다.
    after_first_save는 첫 접수 시각부터 끊은 때까지의 초다. 첫 저장이 끝난 시각은 그보다 조금 늦다.
    """
    js = f"""const ids=db.notifications.find({{requestId:/^{prefix}/}},{{_id:1}}).toArray().map(d=>d._id);
      JSON.stringify({{saved:ids.length,outbox:Object.fromEntries(db.notification_outboxes.aggregate([
      {{$match:{{notificationId:{{$in:ids}}}}}},{{$group:{{_id:"$outboxStatus",n:{{$sum:1}}}}}}]).toArray().map(d=>[d._id,d.n]))}})"""
    first = min(at for _, at in rows(prefix).values())
    sent = sum(1 for times in sends(prefix).values() if min(times) <= stopped)
    return {**json.loads(mongo(js)), "sent": sent, "after_first_save": round(stopped - first, 2)}


def left(prefix, total):
    """회차 하나가 끝난 뒤의 저장되지 않은 수, 저장됐지만 나가지 않은 수, 끝나지 않은 수."""
    current, sent = rows(prefix), sends(prefix)
    return {
        "not_saved": total - len(current),
        "never_sent": sum(1 for i in current if i not in sent),
        "unfinished": sum(1 for s, _ in current.values() if s not in ("SENT", "DEAD", "SUPPRESSED", "OUTCOME_UNKNOWN")),
    }


def publish_failures():
    """service 로그에 남은 발행 주기 실패의 누계."""
    return open(f"{OUT}/service-0.log").read().count("publish tick failed")


def freeze(rounds=10):
    """첫 저장을 확인하고 0~2초 사이에 service 프로세스를 5초 멈췄다가 잇는다(긴 GC나 VM 정지).

    멈추는 때는 첫 발송이 아니라 첫 저장에서 잰다. 첫 발송까지의 시간은 버전마다 다르다.
    """
    base = results()
    total, interrupted = 0, []
    for r in range(rounds):
        prefix = f"freeze-{r:02d}-"
        names = ids(prefix, 100)
        total += len(names)
        produce(names)
        wait_saved(prefix, 1, 20)
        time.sleep(rng.random() * 2)
        service = procs[("service", 0)][0]
        service.send_signal(signal.SIGSTOP)
        stopped = time.time()
        interrupted.append(interrupted_at(prefix, stopped))
        time.sleep(max(0, stopped + 5 - time.time()))
        service.send_signal(signal.SIGCONT)
        wait_done(prefix, len(names), 8)
    wait_done("freeze-", total, 60)
    for r, each in enumerate(interrupted):
        each.update(left(f"freeze-{r:02d}-", 100))
    return {**summarize("freeze-", total, base), "interrupted": interrupted}


def kill(rounds=4):
    """200건을 모두 저장한 직후 service를 SIGKILL로 끝내고 다시 띄운다.

    다시 뜬 service는 broker가 죽은 consumer를 뺄 때까지 partition을 받지 못하므로, 확인용 다섯 건이 저장된 뒤에 다음 회차를 넣는다.
    dispatch_results에는 확인용 건의 시도도 들어 있다.
    """
    base = results()
    total, interrupted = 0, []
    for r in range(rounds):
        prefix = f"kill-{r:02d}-"
        names = ids(prefix, 200)
        total += len(names)
        produce(names)
        wait_saved(prefix, len(names), 30)
        process = procs.pop(("service", 0))[0]
        process.send_signal(signal.SIGKILL)
        stopped = time.time()
        process.wait()
        interrupted.append(interrupted_at(prefix, stopped))
        log("killed", r, json.dumps(interrupted[-1]))
        start("service", 0)
        healthy(("service", 0))
        probe = f"probe-{r:02d}-"
        wait_done(prefix, len(names), 60)
        produce(ids(probe, 5))
        wait_saved(probe, 5, 120)
        wait_done(probe, 5, 60)
    wait_done("kill-", total, 100)
    for r, each in enumerate(interrupted):
        each.update(left(f"kill-{r:02d}-", 200))
    return {**summarize("kill-", total, base), "interrupted": interrupted}


os.makedirs(OUT, exist_ok=True)
open(SENDS, "a").close()
scenarios = sys.argv[3:] or ["trickle", "burst", "freeze", "kill"]
for name in ("requested", "requested.dlt", "dispatch", "dispatch.dlt"):
    sh("docker", "exec", KAFKA, "/opt/kafka/bin/kafka-topics.sh", "--bootstrap-server", BROKER, "--create", "--if-not-exists", "--topic", f"{TOPIC}.{name}", "--partitions", "5")
stub = subprocess.Popen([sys.executable, f"{HERE}/stub.py", SENDS, str(STUB_PORT), VENDOR_DELAY])
producer = subprocess.Popen(
    ["docker", "exec", "-i", KAFKA, "/opt/kafka/bin/kafka-console-producer.sh", "--bootstrap-server", BROKER, "--topic", f"{TOPIC}.requested",
     "--property", "parse.key=true", "--property", "key.separator=|"],
    stdin=subprocess.PIPE, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, text=True)
report = {"variant": variant, "run": int(run)}
try:
    start("service", 0)
    for w in range(WORKERS):
        start("worker", w)
    for key in list(procs):
        healthy(key)
    produce(ids("warmup-", 200))
    wait_done("warmup-", 200, 40)
    warmed = collections.Counter(s for s, _ in rows("warmup-").values())
    if warmed != {"SENT": 200}:
        raise RuntimeError(f"warmup {dict(warmed)}")
    log("ready")
    for name in scenarios:
        failures = publish_failures()
        report[name] = globals()[name]()
        report[name]["publish_tick_failures"] = publish_failures() - failures
        log(name, json.dumps(report[name], ensure_ascii=False))
        json.dump(report, open(f"{OUT}/result.json", "w"), ensure_ascii=False, indent=1)
finally:
    for process, _ in procs.values():
        process.send_signal(signal.SIGCONT)
        process.terminate()
    for process, _ in procs.values():
        try:
            process.wait(40)
        except subprocess.TimeoutExpired:
            process.kill()
    producer.stdin.close()
    producer.terminate()
    stub.kill()
