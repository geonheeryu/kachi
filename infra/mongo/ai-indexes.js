// ai-service 데이터베이스의 story_summaries, stories, ai_story_quarantines, ai_outbox 인덱스.
// 가장 최근 DEVELOPMENT 버전 조회가 (storyId, developmentKind, version) 인덱스를 쓴다.
// 요약을 가장 오래 기다린 story 조회가 oldestPendingAt 인덱스를, 격리된 story 조회가 status 인덱스를 쓴다.
// 가장 오래된 미발행 outbox 행 조회가 (status, createdAt) 인덱스를 쓴다.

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
  { oldestPendingAt: 1 },
  {
    name: "ix_stories_oldest_pending_at",
    background: true
  }
);

database.ai_story_quarantines.createIndex(
  { status: 1 },
  {
    name: "ix_ai_story_quarantines_status",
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
