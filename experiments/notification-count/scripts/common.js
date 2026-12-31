// 두 측정이 함께 쓰는 알림, 시간 재기, 키워드와 기간
const TOTAL = Number(process.env.TOTAL || 1_000_000);
const WARMUP = 5;
const REPEAT = 50;
const DAY = 24 * 60 * 60 * 1_000;
const DAYS = 30;
const START = Date.UTC(2026, 0, 1);
const UNTIL = new Date(START + DAYS * DAY);
const STEP = (DAYS * DAY) / TOTAL;
const STATUSES = ["REQUESTED", "PROCESSING", "RETRY_WAIT", "SENT", "FAILED", "SUPPRESSED", "DEAD", "OUTCOME_UNKNOWN"];
const CHANNELS = ["SLACK", "DISCORD", "TELEGRAM", "SMS", "KAKAO", "EMAIL"];
const KEYWORDS = Array.from({ length: 1_000 }, (_, i) => `keyword-${String(i + 1).padStart(4, "0")}`);

const lab = db.getSiblingDB("count");
const list = lab.notifications;

// notification-service가 지금 가진 index
const CURRENT = [
  [{ requestId: 1 }, { unique: true }],
  [{ status: 1, resendCount: 1, updatedAt: 1 }],
  [{ status: 1, claimedAt: 1 }],
  [{ status: 1, lastTransitionAt: 1, _id: 1 }],
  [{ recipientId: 1, status: 1, requestedAt: -1, _id: -1 }],
  [{ status: 1, channel: 1, requestedAt: -1, _id: -1 }]
];
const SEARCH = "status_1_channel_1_requestedAt_-1__id_-1";
const RECEIVED = "recipientId_1_status_1_requestedAt_-1__id_-1";

// 되풀이해도 같은 값이 나오는 난수(mulberry32)
function randomFrom(seed) {
  let state = seed;
  return () => {
    state = (state + 0x6d2b79f5) | 0;
    let mixed = Math.imul(state ^ (state >>> 15), 1 | state);
    mixed = (mixed + Math.imul(mixed ^ (mixed >>> 7), 61 | mixed)) ^ mixed;
    return ((mixed ^ (mixed >>> 14)) >>> 0) / 4_294_967_296;
  };
}

// n번째 키워드를 1/n에 비례하게 고름
const cumulative = [];
KEYWORDS.reduce((sum, _, i) => (cumulative[i] = sum + 1 / (i + 1)), 0);
function pick(random) {
  const at = random() * cumulative[cumulative.length - 1];
  let low = 0;
  let high = cumulative.length - 1;
  while (low < high) {
    const middle = (low + high) >> 1;
    if (cumulative[middle] <= at) low = middle + 1;
    else high = middle;
  }
  return KEYWORDS[low];
}

// 열에 하나는 키워드가 둘
function keywordsOf(sequence, random) {
  const first = pick(random);
  if (sequence % 10 !== 0) return [first];
  let second = pick(random);
  while (second === first) second = pick(random);
  return [first, second];
}

// 1,000건마다 SENT 950, SUPPRESSED 40, DEAD 9, OUTCOME_UNKNOWN 1
function statusOf(sequence) {
  const slot = sequence % 1_000;
  if (slot < 950) return "SENT";
  if (slot < 990) return "SUPPRESSED";
  return slot < 999 ? "DEAD" : "OUTCOME_UNKNOWN";
}

const REASONS = {
  SENT: null,
  SUPPRESSED: "recipient unavailable: REVOKED",
  DEAD: "vendor transient error",
  OUTCOME_UNKNOWN: "vendor outcome unknown: java.net.SocketTimeoutException"
};

function document(sequence, random) {
  const at = Math.floor(START + sequence * STEP);
  const id = at.toString(16).padStart(12, "0") + sequence.toString(16).padStart(20, "0");
  const status = statusOf(sequence);
  return {
    _id: `${id.slice(0, 8)}-${id.slice(8, 12)}-7${id.slice(13, 16)}-8${id.slice(17, 20)}-${id.slice(20)}`,
    requestId: `request-${sequence}`,
    recipientId: `user-${sequence % 1_009}`,
    channel: sequence % 3 === 0 ? "TELEGRAM" : "SLACK",
    status,
    failureReason: REASONS[status],
    requestedAt: new Date(at),
    updatedAt: new Date(at + 2_000),
    lastTransitionAt: new Date(at + 2_000),
    claimedAt: null,
    resendCount: 0,
    keywords: keywordsOf(sequence, random),
    message: `${sequence} `.padEnd(500, "x")
  };
}

function fill() {
  const random = randomFrom(417);
  list.drop();
  for (let from = 0; from < TOTAL; from += 10_000) {
    const batch = [];
    for (let i = from; i < Math.min(from + 10_000, TOTAL); i++) batch.push(document(i, random));
    list.insertMany(batch, { ordered: false });
  }
  CURRENT.forEach(([key, options]) => list.createIndex(key, options || {}));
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

// 되풀이해 재고, 마지막에 한 번 더 돌려 실제로 읽은 양을 profiler로 셈
function measure(run, repeat = REPEAT) {
  const values = [];
  let rows;
  for (let i = 0; i < WARMUP + repeat; i++) values.push(elapsed(() => { rows = run(); }));
  lab.system.profile.drop();
  lab.setProfilingLevel(2);
  run();
  lab.setProfilingLevel(0);
  const read = lab.system.profile.find({ ns: "count.notifications", op: { $in: ["query", "command", "getmore"] } }).toArray();
  return {
    ...rows,
    keys: read.reduce((sum, it) => sum + (it.keysExamined || 0), 0),
    docs: read.reduce((sum, it) => sum + (it.docsExamined || 0), 0),
    plans: [...new Set(read.flatMap((it) => (it.planSummary || "").match(/[A-Z_]+ \{[^}]*\}|COLLSCAN/g) || []))],
    p50: percentile(values.slice(WARMUP), 0.5),
    p95: percentile(values.slice(WARMUP), 0.95)
  };
}

const total = (groups) => ({ groups: groups.length, counted: groups.reduce((sum, it) => sum + it.n, 0) });
const PERIODS = { "24시간": 1, "7일": 7, "30일": DAYS };
const SETS = { "가장 많은 20개": KEYWORDS.slice(0, 20), "가운데 20개": KEYWORDS.slice(490, 510), "가장 많은 1개": KEYWORDS.slice(0, 1), "가운데 1개": KEYWORDS.slice(499, 500) };

function measureCounts(count, repeat) {
  return Object.fromEntries(Object.entries(SETS).map(([set, keywords]) => [set, Object.fromEntries(
    Object.entries(PERIODS).map(([period, days]) => {
      const from = new Date(UNTIL.getTime() - days * DAY);
      return [period, measure(() => total(count(keywords, from)), repeat)];
    })
  )]));
}
