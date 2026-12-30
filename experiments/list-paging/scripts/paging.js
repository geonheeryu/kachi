// 목록을 건너뛸 건수(offset)로 읽을 때와 이어 읽을 위치(cursor)로 읽을 때의 비교
const TOTAL = Number(process.env.TOTAL || 1_000_000);
const MINE = TOTAL / 10;
const OTHERS = 1_000;
const SIZE = 20;
const DEPTHS = [0, MINE / 100, MINE / 10, MINE - SIZE];
const WARMUP = 10;
const REPEAT = 100;
const ME = "me";
const START = Date.UTC(2026, 0, 1);

const paging = db.getSiblingDB("paging");
const list = paging.notifications;
const sort = { requestedAt: -1, _id: -1 };

function document(sequence, recipientId) {
  const at = START + sequence * 1_000;
  const id = at.toString(16).padStart(12, "0") + sequence.toString(16).padStart(20, "0");
  return {
    _id: `${id.slice(0, 8)}-${id.slice(8, 12)}-7${id.slice(13, 16)}-8${id.slice(17, 20)}-${id.slice(20)}`,
    recipientId,
    status: "SENT",
    requestedAt: new Date(at),
    channel: "SLACK",
    keywords: ["nvidia"],
    message: `${sequence} `.padEnd(500, "x")
  };
}

function fill() {
  list.drop();
  for (let from = 0; from < TOTAL; from += 10_000) {
    const batch = [];
    for (let i = from; i < from + 10_000; i++) {
      // 열 건 가운데 한 건이 내 알림
      batch.push(document(i, i % (TOTAL / MINE) === 0 ? ME : `other-${i % OTHERS}`));
    }
    list.insertMany(batch, { ordered: false });
  }
  list.createIndex({ recipientId: 1, status: 1, requestedAt: -1, _id: -1 });
}

function byOffset(depth, recipientId = ME) {
  return list.find({ recipientId, status: "SENT" }).sort(sort).skip(depth).limit(SIZE);
}

// notification-service의 받은 알림 조회와 같은 조건
function byCursor(after, recipientId = ME) {
  const filter = { recipientId, status: "SENT" };
  if (after) {
    filter.requestedAt = { $lte: after.requestedAt };
    filter.$or = [{ requestedAt: { $lt: after.requestedAt } }, { _id: { $lt: after._id } }];
  }
  return list.find(filter).sort(sort).limit(SIZE);
}

function positionBefore(depth) {
  return depth === 0 ? null : list.find({ recipientId: ME, status: "SENT" }).sort(sort).skip(depth - 1).limit(1).next();
}

function elapsed(work) {
  const started = process.hrtime.bigint();
  work();
  return Number(process.hrtime.bigint() - started) / 1e6;
}

function percentile(values, p) {
  const sorted = [...values].sort((a, b) => a - b);
  return +sorted[Math.ceil(sorted.length * p) - 1].toFixed(2);
}

function examined(cursor) {
  const stats = cursor.explain("executionStats").executionStats;
  return { keys: stats.totalKeysExamined, docs: stats.totalDocsExamined };
}

function measureDepth(depth) {
  const after = positionBefore(depth);
  const offset = [];
  const cursor = [];
  for (let i = 0; i < WARMUP + REPEAT; i++) {
    const pair = [
      () => offset.push(elapsed(() => byOffset(depth).toArray())),
      () => cursor.push(elapsed(() => byCursor(after).toArray()))
    ];
    // 앞에 재는 쪽을 회차마다 바꿈
    (i % 2 === 0 ? pair : pair.reverse()).forEach((run) => run());
  }
  const same = JSON.stringify(byOffset(depth).toArray()) === JSON.stringify(byCursor(after).toArray());
  const summary = (values) => ({ p50: percentile(values.slice(WARMUP), 0.5), p95: percentile(values.slice(WARMUP), 0.95) });
  return {
    depth, same,
    offset: { ...examined(byOffset(depth)), ...summary(offset) },
    cursor: { ...examined(byCursor(after)), ...summary(cursor) }
  };
}

function measureCount() {
  const values = [];
  for (let i = 0; i < WARMUP + REPEAT; i++) {
    values.push(elapsed(() => list.countDocuments({ recipientId: ME, status: "SENT" })));
  }
  return { p50: percentile(values.slice(WARMUP), 0.5), p95: percentile(values.slice(WARMUP), 0.95) };
}

// 다섯 페이지를 읽는 사이마다 목록을 한 번 바꾸고, 두 번 보인 건수와 빠진 건수를 셈
function readFivePages(kind, change) {
  const recipientId = `reader-${kind}-${change}`;
  const add = (sequence) => list.insertOne({ ...document(sequence, recipientId), _id: `${recipientId}-${sequence}` });
  for (let i = 0; i < 200; i++) add(TOTAL + i);
  const expected = list.find({ recipientId }).sort(sort).limit(SIZE * 5).toArray().map((it) => it._id);

  const seen = [];
  let after = null;
  for (let page = 0; page < 5; page++) {
    const rows = (kind === "offset" ? byOffset(page * SIZE, recipientId) : byCursor(after, recipientId)).toArray();
    seen.push(...rows.map((it) => it._id));
    after = rows[rows.length - 1];
    if (change === "insert") add(TOTAL + 1_000 + page);
    else list.deleteOne({ _id: rows[0]._id });
  }
  list.deleteMany({ recipientId });

  return {
    kind, change,
    twice: seen.length - new Set(seen).size,
    missed: expected.filter((id) => !seen.includes(id)).length
  };
}

fill();
print(JSON.stringify({
  mongo: db.version(),
  documents: list.countDocuments(),
  mine: list.countDocuments({ recipientId: ME, status: "SENT" }),
  depths: DEPTHS.map(measureDepth),
  count: measureCount(),
  changes: ["insert", "delete"].flatMap((change) => ["offset", "cursor"].map((kind) => readFivePages(kind, change)))
}, null, 2));
