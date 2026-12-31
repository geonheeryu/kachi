
const databaseName = process.env.MONGO_DATABASE
  || "kachi_notification";

const database = db.getSiblingDB(databaseName);

database.notifications.createIndex(
  { requestId: 1 },
  {
    name: "ux_notifications_request_id",
    unique: true,
    background: true
  }
);

database.notifications.createIndex(
  { status: 1, resendCount: 1, updatedAt: 1 },
  {
    name: "idx_notifications_status_resend_count_updated_at",
    background: true
  }
);

database.notifications.createIndex(
  { status: 1, claimedAt: 1 },
  {
    name: "idx_notifications_stuck_processing",
    background: true
  }
);

database.notifications.createIndex(
  { status: 1, lastTransitionAt: 1, _id: 1 },
  {
    name: "idx_notifications_stalled",
    background: true
  }
);

// 수신자가 받은 알림을 최근 순으로 읽는 조회의 인덱스
database.notifications.createIndex(
  { recipientId: 1, status: 1, requestedAt: -1, _id: -1 },
  {
    name: "idx_notifications_received",
    background: true
  }
);

// 관리자가 수신자를 고르지 않고 알림을 최근 순으로 찾는 조회의 인덱스
database.notifications.createIndex(
  { status: 1, channel: 1, requestedAt: -1, _id: -1 },
  {
    name: "idx_notifications_status_channel_requested_at",
    background: true
  }
);

database.notification_histories.createIndex(
  { notificationId: 1, createdAt: 1 },
  {
    name: "idx_notification_histories_notification_id_created_at",
    background: true
  }
);

database.notification_outboxes.createIndex(
  { outboxStatus: 1, nextRetryAt: 1, createdAt: 1 },
  {
    name: "idx_notification_outboxes_publishable",
    background: true
  }
);

database.notification_outboxes.createIndex(
  { outboxStatus: 1, claimedAt: 1 },
  {
    name: "idx_notification_outboxes_stale_publishing",
    background: true
  }
);

// 가장 오래된 미발행 행 조회의 인덱스
database.notification_outboxes.createIndex(
  { outboxStatus: 1, createdAt: 1 },
  {
    name: "idx_notification_outboxes_status_created_at",
    background: true
  }
);

database.notification_outboxes.createIndex(
  { notificationId: 1 },
  {
    name: "idx_notification_outboxes_notification_id",
    background: true
  }
);

// 관리자의 조작 기록을 최근 순으로 읽는 조회의 인덱스
database.notification_operations.createIndex(
  { operatedAt: -1, _id: -1 },
  {
    name: "idx_notification_operations_operated_at",
    background: true
  }
);

database.notification_operations.createIndex(
  { type: 1, operatedAt: -1, _id: -1 },
  {
    name: "idx_notification_operations_type_operated_at",
    background: true
  }
);
