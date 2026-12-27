package me.rgunny.kachi.story.adapter.monitoring

/** story-service 업무 지표의 이름, tag key, tag 값 계약. */
object StoryMetricContract {

    const val ASSEMBLY = "kachi.story.assembly"
    const val ASSEMBLY_STORY_ARTICLES = "kachi.story.assembly.story.articles"
    const val ASSEMBLY_DELAY = "kachi.story.assembly.delay"
    const val MERGE = "kachi.story.merge"
    const val MERGE_RUN = "kachi.story.merge.run"
    const val CLOSE = "kachi.story.close"
    const val CLOSE_RUN = "kachi.story.close.run"
    const val INFERENCE_CALL = "kachi.story.inference.call"
    const val INFERENCE_CALL_DURATION = "kachi.story.inference.call.duration"
    const val INFERENCE_CIRCUIT_OPEN = "kachi.story.inference.circuit.open"
    const val SPLIT_AUTO = "kachi.story.split.auto"
    const val DLT = "kachi.story.dlt"
    const val OUTBOX_PENDING_OLDEST_AGE = "kachi.story.outbox.pending.oldest.age"
    const val OUTBOX_DEAD_COUNT = "kachi.story.outbox.dead.count"
    const val OUTBOX_BACKLOG_LAST_SUCCESS_TIMESTAMP = "kachi.story.outbox.backlog.last.success.timestamp"

    const val TAG_RESULT = "result"
    const val TAG_TARGET = "target"
    const val TAG_FAILURE_CODE = "failure_code"
    const val TAG_OUTCOME = "outcome"
    const val TAG_REASON = "reason"
    const val TAG_MESSAGE = "message"

    const val ASSEMBLY_AUTO_MERGED = "auto_merged"
    const val ASSEMBLY_JUDGED_MERGED = "judged_merged"
    const val ASSEMBLY_JUDGED_NEW_STORY = "judged_new_story"
    const val ASSEMBLY_NEW_STORY = "new_story"
    const val ASSEMBLY_REPLAYED = "replayed"
    const val ASSEMBLY_INVALID = "invalid"
    const val ASSEMBLY_FAILED = "failed"

    const val MERGE_MERGED = "merged"
    const val MERGE_CONFLICTED = "conflicted"
    const val MERGE_INDEX_REASSIGN_FAILED = "index_reassign_failed"

    const val CLOSE_CLOSED = "closed"
    const val CLOSE_CONFLICTED = "conflicted"
    const val CLOSE_INDEX_DELETE_FAILED = "index_delete_failed"

    const val RUN_COMPLETED = "completed"
    const val RUN_ALREADY_RUNNING = "already_running"
    const val RUN_LOCK_UNAVAILABLE = "lock_unavailable"
    const val RUN_ERROR = "error"

    const val CALL_SUCCESS = "success"
    const val CALL_FAILED = "failed"
    const val CALL_NOT_PERMITTED = "not_permitted"
    const val CALL_FAILURE_CODE_NONE = "NONE"

    const val SPLIT_ACCEPTED = "accepted"
    const val SPLIT_REJECTED = "rejected"
    const val SPLIT_REPLAYED = "replayed"
    const val SPLIT_REASON_NONE = "none"

    const val DLT_ARTICLE = "article"
    const val DLT_SPLIT_REQUEST = "split_request"
}
