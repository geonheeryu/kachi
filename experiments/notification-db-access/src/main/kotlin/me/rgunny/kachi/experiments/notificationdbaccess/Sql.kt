package me.rgunny.kachi.experiments.notificationdbaccess

/** 모든 방식이 함께 쓰는 SQL 문장. */
object Sql {

    const val WORKER_ID = "worker-experiment"

    const val HISTORIES_PER_MULTI = 5

    const val CLAIM = """
        UPDATE notification
        SET status = 'PROCESSING', failure_reason = NULL, updated_at = ?, last_transition_at = ?, claimed_at = ?, claimed_by = ?
        WHERE id = ? AND status = 'PUBLISHED'"""

    const val COMPLETE = """
        UPDATE notification
        SET status = 'SENT', dispatch_attempts = dispatch_attempts + 1, updated_at = ?, last_transition_at = ?
        WHERE id = ? AND status = 'PROCESSING' AND claimed_at = ? AND claimed_by = ?"""

    const val INSERT_HISTORY = """
        INSERT INTO notification_history (notification_id, from_status, to_status, created_at)
        VALUES (?, ?, ?, ?)"""

    const val SELECT_PENDING = """
        SELECT id, notification_id FROM notification_outbox
        WHERE status = 'PENDING' ORDER BY created_at, id LIMIT ? FOR UPDATE SKIP LOCKED"""

    const val SELECT_STATUS = "SELECT status FROM notification WHERE id = ?"

    const val SELECT_OUTBOX_STATUS = "SELECT COUNT(*) FROM notification_outbox WHERE notification_id = ?"

    const val SELECT_WITH_SLEEP = "SELECT SLEEP(?), status FROM notification WHERE id = ?"

    const val SELECT_SESSION = "SELECT CONCAT(@@transaction_isolation, ' autocommit=', @@autocommit)"

    fun publishOutbox(size: Int): String =
        "UPDATE notification_outbox SET status = 'PUBLISHED', published_at = ? WHERE id IN (${placeholders(size)})"

    fun publishNotifications(size: Int): String =
        "UPDATE notification SET status = 'PUBLISHED', updated_at = ?, last_transition_at = ? " +
            "WHERE id IN (${placeholders(size)}) AND status = 'REQUESTED'"

    fun insertHistories(size: Int): String =
        "INSERT INTO notification_history (notification_id, from_status, to_status, created_at) VALUES " +
            List(size) { "(?, ?, ?, ?)" }.joinToString()

    private fun placeholders(size: Int): String = List(size) { "?" }.joinToString()
}
