// 측정 넷이 함께 쓰는 알림, 조회 조건, 시간 재기
const TOTAL = Number(process.env.TOTAL || 1_000_000);
const SIZE = 20;
const WARMUP = 5;
const REPEAT = 50;
const START = Date.UTC(2026, 0, 1);
const STATUSES = ["REQUESTED", "PROCESSING", "RETRY_WAIT", "SENT", "FAILED", "SUPPRESSED", "DEAD", "OUTCOME_UNKNOWN"];
const CHANNELS = ["SLACK", "DISCORD", "TELEGRAM", "SMS", "KAKAO", "EMAIL"];
const FAILED_STATUSES = ["DEAD", "OUTCOME_UNKNOWN"];
const FROM = new Date(START);
const UNTIL = new Date(START + TOTAL * 1_000);

const lab = db.getSiblingDB("search");
const list = lab.notifications;
const sort = { requestedAt: -1, _id: -1 };

// notification-service가 지금 가진 index
const CURRENT = [
  { status: 1, resendCount: 1, updatedAt: 1 },
  { status: 1, claimedAt: 1 },
  { status: 1, lastTransitionAt: 1, _id: 1 },
  { recipientId: 1, status: 1, requestedAt: -1, _id: -1 }
];
const CANDIDATES = {
  time: { requestedAt: -1, _id: -1 },
  status: { status: 1, requestedAt: -1, _id: -1 },
  statusChannel: { status: 1, channel: 1, requestedAt: -1, _id: -1 }
};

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

function document(sequence) {
  const at = START + sequence * 1_000;
  const id = at.toString(16).padStart(12, "0") + sequence.toString(16).padStart(20, "0");
  const status = statusOf(sequence);
  return {
    _id: `${id.slice(0, 8)}-${id.slice(8, 12)}-7${id.slice(13, 16)}-8${id.slice(17, 20)}-${id.slice(20)}`,
    requestId: `request-${sequence}`,
    recipientId: `user-${sequence % 1_009}`,
    // DISCORD는 기간의 맨 앞 1,000초에만 있음
    channel: sequence < 1_000 ? "DISCORD" : sequence % 3 === 0 ? "TELEGRAM" : "SLACK",
    status,
    failureReason: REASONS[status],
    requestedAt: new Date(at),
    updatedAt: new Date(at + 2_000),
    lastTransitionAt: new Date(at + 2_000),
    claimedAt: null,
    resendCount: 0,
    keywords: ["nvidia"],
    message: `${sequence} `.padEnd(500, "x")
  };
}

function fill() {
  list.drop();
  for (let from = 0; from < TOTAL; from += 10_000) {
    const batch = [];
    for (let i = from; i < Math.min(from + 10_000, TOTAL); i++) batch.push(document(i));
    list.insertMany(batch, { ordered: false });
  }
  CURRENT.forEach((key) => list.createIndex(key));
}

// 고르지 않은 상태와 채널은 모든 값을 나열해 index의 순서로 읽게 함
function filter({ statuses, channel, recipientId, reason, contains, after, exclude }) {
  const where = {
    status: { $in: statuses || (reason || contains ? STATUSES.filter((it) => it !== "SENT") : STATUSES) },
    channel: { $in: channel ? [channel] : CHANNELS },
    requestedAt: { $gte: FROM, $lt: UNTIL }
  };
  if (recipientId) where.recipientId = recipientId;
  if (reason) where.failureReason = { $regex: `^${reason}` };
  if (contains) where.failureReason = { $regex: contains };
  if (after) {
    where.requestedAt.$lte = after.requestedAt;
    if (exclude) where.$nor = [{ requestedAt: after.requestedAt, _id: { $gte: after._id } }];
    else where.$or = [{ requestedAt: { $lt: after.requestedAt } }, { _id: { $lt: after._id } }];
  }
  return where;
}

const QUERIES = {
  "조건 없음": {},
  "실패(DEAD, OUTCOME_UNKNOWN)": { statuses: FAILED_STATUSES },
  "실패, 맞는 것이 없는 상태": { statuses: ["RETRY_WAIT"] },
  "SENT이고 드문 채널": { statuses: ["SENT"], channel: "DISCORD" },
  "맞는 것이 없는 채널": { channel: "EMAIL" },
  "수신자": { recipientId: "user-7" },
  "사유": { reason: "vendor outcome unknown" },
  "맞는 것이 없는 사유": { reason: "invalid recipient" },
  "사유(포함)": { contains: "SocketTimeout" },
  "맞는 것이 없는 사유(포함)": { contains: "status=404" }
};

function elapsed(work) {
  const started = process.hrtime.bigint();
  work();
  return Number(process.hrtime.bigint() - started) / 1e6;
}

function percentile(values, p) {
  const sorted = [...values].sort((a, b) => a - b);
  return +sorted[Math.ceil(sorted.length * p) - 1].toFixed(2);
}

function indexesOf(stage, names = new Set()) {
  if (!stage) return names;
  if (stage.indexName) names.add(stage.indexName);
  if (stage.stage === "COLLSCAN") names.add("COLLSCAN");
  if (stage.stage === "SORT") names.add("SORT");
  [stage.inputStage, ...(stage.inputStages || [])].forEach((it) => indexesOf(it, names));
  return names;
}

function measure(condition) {
  const run = () => list.find(filter(condition)).sort(sort).limit(SIZE);
  const values = [];
  let rows = 0;
  for (let i = 0; i < WARMUP + REPEAT; i++) values.push(elapsed(() => { rows = run().toArray().length; }));
  const explained = run().explain("executionStats");
  const stats = explained.executionStats;
  return {
    rows,
    keys: stats.totalKeysExamined,
    docs: stats.totalDocsExamined,
    plan: [...indexesOf(explained.queryPlanner.winningPlan)].sort(),
    p50: percentile(values.slice(WARMUP), 0.5),
    p95: percentile(values.slice(WARMUP), 0.95)
  };
}

const SEARCH = "status_1_channel_1_requestedAt_-1__id_-1";
const RECEIVED = "recipientId_1_status_1_requestedAt_-1__id_-1";
const MISS = { contains: "status=404" };
const HIT = { contains: "SocketTimeout" };

function find(condition, hinted) {
  const cursor = list.find(filter(condition)).sort(sort).limit(SIZE);
  return hinted ? cursor.hint(condition.recipientId ? RECEIVED : SEARCH) : cursor;
}

// 한 번의 실행이 실제로 읽은 양. explain은 plan cache를 쓰지 않아 profiler로 잼
function executed(condition, hinted) {
  lab.setProfilingLevel(2);
  find(condition, hinted).toArray();
  lab.setProfilingLevel(0);
  const last = lab.system.profile.find({ op: "query", ns: "search.notifications" }).sort({ ts: -1 }).limit(1).toArray()[0];
  return { keys: last.keysExamined, docs: last.docsExamined, sorted: Boolean(last.hasSortStage), plan: last.planSummary };
}

function repeat(condition, hinted) {
  const values = [];
  let rows = 0;
  for (let i = 0; i < WARMUP + REPEAT; i++) values.push(elapsed(() => { rows = find(condition, hinted).toArray().length; }));
  return {
    rows,
    ...executed(condition, hinted),
    p50: percentile(values.slice(WARMUP), 0.5),
    p95: percentile(values.slice(WARMUP), 0.95)
  };
}

function forget() {
  list.getPlanCache().clear();
}
