// ai-service 데이터베이스의 story_summaries 인덱스.
// 가장 최근 DEVELOPMENT 버전 조회가 (storyId, developmentKind, version) 인덱스를 쓴다.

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
