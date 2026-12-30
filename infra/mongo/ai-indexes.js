// ai-service 데이터베이스의 story_summaries, stories, story_articles, ai_story_quarantines, ai_outbox 인덱스.
// 가장 최근 DEVELOPMENT 버전 조회가 (storyId, developmentKind, version) 인덱스를 쓴다.
// 예정 시각이 지난 story 조회가 summaryDueAt 인덱스를, 요약을 가장 오래 기다린 story 조회가 oldestPendingAt 인덱스를 쓴다.
// 격리된 story의 집계가 quarantinedAt 인덱스를, 분리 응답을 기다리는 기사의 집계가 split.requestedAt 부분 인덱스를 쓴다.
// 요약할 기사 조회가 (storyId, status, seq) 인덱스를, 같은 제목의 조회가 (storyId, titleKey) 인덱스를 쓴다.
// (storyId, seq) unique 인덱스가 한 story에서 같은 일련번호를 두 번 매기지 못하게 한다.
// 제외한 기사의 목록과 집계가 (exclusion.acknowledged, exclusion.excludedAt, _id) 부분 인덱스를 쓴다.
// 상태별 격리 목록이 (status, quarantinedAt, _id) 인덱스를, 한 story의 최근 격리 조회가 (storyId, quarantinedAt) 인덱스를 쓴다.
// 발행할 outbox 행을 종류별로 읽는 조회가 (status, eventType, nextRetryAt, createdAt) 인덱스를, 가장 오래된 미발행 행 조회가 (status, createdAt) 인덱스를 쓴다.

const databaseName = process.env.MONGO_AI_DATABASE
  || "kachi_ai";

const database = db.getSiblingDB(databaseName);

database.story_summaries.createIndex(
  { storyId: 1, developmentKind: 1, version: -1 },
  {
    name: "ix_story_summaries_story_development_kind_version",
    background: true
  }
);

database.stories.createIndex(
  { summaryDueAt: 1 },
  {
    name: "ix_stories_summary_due_at",
    background: true
  }
);

database.stories.createIndex(
  { oldestPendingAt: 1 },
  {
    name: "ix_stories_oldest_pending_at",
    background: true
  }
);

database.stories.createIndex(
  { quarantinedAt: 1 },
  {
    name: "ix_stories_quarantined_at",
    background: true
  }
);

database.story_articles.createIndex(
  { storyId: 1, seq: 1 },
  {
    name: "ux_story_articles_story_seq",
    unique: true,
    background: true
  }
);

database.story_articles.createIndex(
  { storyId: 1, status: 1, seq: 1 },
  {
    name: "ix_story_articles_story_status_seq",
    background: true
  }
);

database.story_articles.createIndex(
  { storyId: 1, titleKey: 1 },
  {
    name: "ix_story_articles_story_title_key",
    background: true
  }
);

database.story_articles.createIndex(
  { "exclusion.acknowledged": 1, "exclusion.excludedAt": -1, _id: -1 },
  {
    name: "ix_story_articles_excluded",
    partialFilterExpression: { status: "EXCLUDED" },
    background: true
  }
);

database.story_articles.createIndex(
  { "split.requestedAt": 1 },
  {
    name: "ix_story_articles_split_pending",
    partialFilterExpression: { status: "SPLIT_PENDING" },
    background: true
  }
);

database.ai_story_quarantines.createIndex(
  { status: 1, quarantinedAt: -1, _id: -1 },
  {
    name: "ix_ai_story_quarantines_status_quarantined_at",
    background: true
  }
);

database.ai_story_quarantines.createIndex(
  { storyId: 1, quarantinedAt: -1 },
  {
    name: "ix_ai_story_quarantines_story_quarantined_at",
    background: true
  }
);

database.ai_outbox.createIndex(
  { status: 1, eventType: 1, nextRetryAt: 1, createdAt: 1 },
  {
    name: "ix_ai_outbox_status_event_type_next_retry_at_created_at",
    background: true
  }
);

database.ai_outbox.createIndex(
  { status: 1, createdAt: 1 },
  {
    name: "ix_ai_outbox_status_created_at",
    background: true
  }
);
