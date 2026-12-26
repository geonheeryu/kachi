package me.rgunny.kachi.notification.domain

import java.time.Instant

class Notification private constructor(

    val id: NotificationId,
    val requestId: String,
    val requester: String,
    val channel: NotificationChannel,
    val recipientId: String,
    val message: String?,
    val origin: NotificationOrigin,
    /**
     * 알림을 접수한 시각(재발송으로 생긴 알림은 다시 보낸 시각).
     */
    val requestedAt: Instant,
    val status: NotificationStatus,
    val failureReason: String?,
    /**
     * 알림 row가 마지막으로 변경된 시각.
     */
    val updatedAt: Instant,
    /**
     * 알림 상태가 마지막으로 전이된 시각.
     */
    val lastTransitionAt: Instant,
    val dispatchAttempts: Int,
    /**
     * 운영자가 이 알림을 다시 보낸 횟수.
     */
    val resendCount: Int,
    /**
     * 이 알림을 만든 재발송(재발송으로 생기지 않았으면 null).
     */
    val resend: NotificationResend?,
    val claimedAt: Instant?,
    val claimedBy: String?,
    /**
     * 이 인스턴스에 이르기까지 쌓였으나 아직 저장되지 않은 상태 전이 이력.
     */
    val uncommittedHistories: List<NotificationHistory>,
) {
    companion object {

        /**
         * 보낼 메시지 없이 멈출 수 있는 상태.
         */
        val STALLED_STATUSES: Set<NotificationStatus> = setOf(
            NotificationStatus.REQUESTED,
            NotificationStatus.RETRY_WAIT,
        )

        /**
         * 클라이언트의 발송요청 수신
         * NotificationStatus: [null --> REQUESTED]
         */
        fun request(
            requestId: String,
            requester: String,
            channel: NotificationChannel,
            recipientId: String,
            message: String?,
            origin: NotificationOrigin,
            now: Instant
        ): Notification {
            require(requestId.isNotBlank()) { "requestId must not be blank" }
            require(requester.isNotBlank()) { "requester must not be blank" }
            require(recipientId.isNotBlank()) { "recipientId must not be blank" }
            require(message == null || message.isNotBlank()) { "message must not be blank" }

            return Notification(
                id = NotificationId.newId(),
                requestId = requestId,
                requester = requester,
                channel = channel,
                recipientId = recipientId,
                message = message,
                origin = origin,
                requestedAt = now,
                status = NotificationStatus.REQUESTED,
                failureReason = null,
                updatedAt = now,
                lastTransitionAt = now,
                dispatchAttempts = 0,
                resendCount = 0,
                resend = null,
                claimedAt = null,
                claimedBy = null,
                uncommittedHistories = emptyList(),
            )
        }

        /**
         * 저장소에 보관된 Notification aggregate snapshot을 복원한다.
         */
        fun restore(
            id: NotificationId,
            requestId: String,
            requester: String,
            channel: NotificationChannel,
            recipientId: String,
            message: String?,
            origin: NotificationOrigin,
            requestedAt: Instant,
            status: NotificationStatus,
            failureReason: String?,
            updatedAt: Instant,
            lastTransitionAt: Instant,
            dispatchAttempts: Int,
            resendCount: Int,
            resend: NotificationResend?,
            claimedAt: Instant?,
            claimedBy: String?,
            uncommittedHistories: List<NotificationHistory> = emptyList(),
        ): Notification {
            require(requestId.isNotBlank()) { "requestId must not be blank" }
            require(requester.isNotBlank()) { "requester must not be blank" }
            require(recipientId.isNotBlank()) { "recipientId must not be blank" }
            require(message == null || message.isNotBlank()) { "message must not be blank" }
            require(dispatchAttempts >= 0) { "dispatchAttempts must not be negative" }
            require(resendCount >= 0) { "resendCount must not be negative" }
            require(claimedBy == null || claimedBy.isNotBlank()) { "claimedBy must not be blank" }
            require((claimedAt == null) == (claimedBy == null)) {
                "claimedAt and claimedBy must be both null or both non-null"
            }
            if (status == NotificationStatus.PROCESSING) {
                require(claimedAt != null && claimedBy != null) {
                    "PROCESSING notification must have claim information"
                }
            } else {
                require(claimedAt == null && claimedBy == null) {
                    "non-PROCESSING notification must not have claim information"
                }
            }

            return Notification(
                id = id,
                requestId = requestId,
                requester = requester,
                channel = channel,
                recipientId = recipientId,
                message = message,
                origin = origin,
                requestedAt = requestedAt,
                status = status,
                failureReason = failureReason,
                updatedAt = updatedAt,
                lastTransitionAt = lastTransitionAt,
                dispatchAttempts = dispatchAttempts,
                resendCount = resendCount,
                resend = resend,
                claimedAt = claimedAt,
                claimedBy = claimedBy,
                uncommittedHistories = uncommittedHistories.toList(),
            )
        }
    }

    /**
     * 발송을 시작할 worker가 알림을 선점하는 함수.
     *
     * NotificationStatus: [REQUESTED | RETRY_WAIT -> PROCESSING]
     */
    fun markProcessing(now: Instant, claimedBy: String): Notification {
        require(claimedBy.isNotBlank()) { "claimedBy must not be blank" }

        if (status == NotificationStatus.PROCESSING) {
            return this
        }
        check(status == NotificationStatus.REQUESTED || status == NotificationStatus.RETRY_WAIT) {
            "markProcessing requires REQUESTED or RETRY_WAIT, current= $status"
        }

        return transition(status, NotificationStatus.PROCESSING, now)
            .copy(claimedAt = now, claimedBy = claimedBy)
    }

    /**
     * 외부 채널 발송 성공 처리.
     * NotificationStatus: [PROCESSING --> SENT]
     */
    fun markSent(now: Instant): Notification {
        return transition(NotificationStatus.PROCESSING, NotificationStatus.SENT, now)
            .copy(dispatchAttempts = dispatchAttempts + 1, claimedAt = null, claimedBy = null)
    }

    /**
     * 외부 채널 발송 실패 처리.
     * NotificationStatus: [PROCESSING --> FAILED]
     */
    fun markFailed(now: Instant, reason: String): Notification {
        require(reason.isNotBlank()) { "reason must not be blank" }

        return transition(NotificationStatus.PROCESSING, NotificationStatus.FAILED, now, reason)
            .copy(dispatchAttempts = dispatchAttempts + 1, claimedAt = null, claimedBy = null)
    }

    /**
     * 수신처가 더 이상 유효하지 않아 발송하지 않고 끝내는 처리.
     * NotificationStatus: [PROCESSING --> SUPPRESSED]
     */
    fun markSuppressed(now: Instant, reason: String): Notification {
        require(reason.isNotBlank()) { "reason must not be blank" }

        return transition(NotificationStatus.PROCESSING, NotificationStatus.SUPPRESSED, now, reason)
            .copy(claimedAt = null, claimedBy = null)
    }

    /**
     * 채널에 나갔는지 모르는 발송을 다시 보내지 않고 끝내는 함수.
     *
     * NotificationStatus: [PROCESSING -> OUTCOME_UNKNOWN]
     */
    fun markOutcomeUnknown(now: Instant, reason: String): Notification {
        require(reason.isNotBlank()) { "reason must not be blank" }

        return transition(NotificationStatus.PROCESSING, NotificationStatus.OUTCOME_UNKNOWN, now, reason)
            .copy(dispatchAttempts = dispatchAttempts + 1, claimedAt = null, claimedBy = null)
    }

    /**
     * 자동 재시도 대기 처리.
     * NotificationStatus: [FAILED --> RETRY_WAIT]
     */
    fun markRetryWait(now: Instant, reason: String): Notification {
        require(reason.isNotBlank()) { "reason must not be blank" }

        return transition(NotificationStatus.FAILED, NotificationStatus.RETRY_WAIT, now, reason)
    }

    /**
     * 자동 재시도 종료 처리.
     * NotificationStatus: [FAILED --> DEAD]
     */
    fun markDead(now: Instant, reason: String): Notification {
        require(reason.isNotBlank()) { "reason must not be blank" }

        if (status == NotificationStatus.DEAD) {
            return this
        }

        return transition(NotificationStatus.FAILED, NotificationStatus.DEAD, now, reason)
    }

    /**
     * 운영자 수동 복구 처리.
     * NotificationStatus: [DEAD --> REQUESTED]
     */
    fun recoverDeadToRequested(now: Instant, reason: String): Notification {
        require(reason.isNotBlank()) { "reason must not be blank" }
        check(status == NotificationStatus.DEAD) {
            "recoverDeadToRequested requires DEAD, current=$status"
        }

        return copy(
            status = NotificationStatus.REQUESTED,
            failureReason = null,
            updatedAt = now,
            lastTransitionAt = now,
            dispatchAttempts = 0,
            claimedAt = null,
            claimedBy = null,
            uncommittedHistories = uncommittedHistories + NotificationHistory.record(
                notificationId = id,
                fromStatus = status,
                toStatus = NotificationStatus.REQUESTED,
                createdAt = now,
                reason = reason,
            ),
        )
    }

    /**
     * 발송이 끝나지 않은 채 오래 머문 알림을 다시 발행할 상태로 되돌리는 함수.
     *
     * NotificationStatus: [REQUESTED | RETRY_WAIT -> REQUESTED]
     * 발행이 끝나지 않은 outbox가 없는 알림이 전제다.
     */
    fun republishToRequested(now: Instant, reason: String): Notification {
        requireStalled("republishToRequested", reason)

        return transition(status, NotificationStatus.REQUESTED, now, reason)
            .copy(failureReason = null)
    }

    /**
     * 재발행 기한을 넘긴 알림을 끝내는 함수.
     *
     * NotificationStatus: [REQUESTED | RETRY_WAIT -> DEAD]
     * 발행이 끝나지 않은 outbox가 없는 알림이 전제다.
     */
    fun expireToDead(now: Instant, reason: String): Notification {
        requireStalled("expireToDead", reason)

        return transition(status, NotificationStatus.DEAD, now, reason)
    }

    /**
     * 운영자가 이 알림을 다시 보내도록, 같은 내용의 새 알림을 만들고 다시 보낸 횟수를 올리는 함수.
     *
     * 두 알림을 한 트랜잭션에 저장하는 것이 전제다.
     * 이미 도착했거나 나가는 중인 알림이면 수신자가 두 번 받을 수 있다(ADR 062).
     */
    fun resend(now: Instant, reason: String): ResentNotification {
        val count = resendCount + 1
        val created = Notification(
            id = NotificationId.newId(),
            requestId = "resend:${id.id}:$count",
            requester = requester,
            channel = channel,
            recipientId = recipientId,
            message = message,
            // 수집부터 도착까지의 시간 지표에서 재발송을 뺌(ADR 058)
            origin = origin.copy(earliestCollectedAt = null),
            requestedAt = now,
            status = NotificationStatus.REQUESTED,
            failureReason = null,
            updatedAt = now,
            lastTransitionAt = now,
            dispatchAttempts = 0,
            resendCount = 0,
            resend = NotificationResend(originalId = id, reason = reason),
            claimedAt = null,
            claimedBy = null,
            uncommittedHistories = emptyList(),
        )
        return ResentNotification(original = copy(updatedAt = now, resendCount = count), created = created)
    }

    fun canRepublish(): Boolean = status in STALLED_STATUSES

    fun canRetry(maxAttempts: Int): Boolean {
        require(maxAttempts > 0) { "maxAttempts must be positive" }
        return dispatchAttempts < maxAttempts
    }

    private fun requireStalled(transitionName: String, reason: String) {
        require(reason.isNotBlank()) { "reason must not be blank" }
        check(canRepublish()) {
            "$transitionName requires one of $STALLED_STATUSES, current=$status"
        }
    }

    /**
     * 상태 전이의 최종 가드.
     *
     * 멱등 마커와 저장소 유니크 제약을 통과해도 같은 알림 row에서 허용되지 않는 상태 변경은 여기서 차단한다.
     * 통과하면 전이 이력을 덧붙인 새 인스턴스를 돌려준다.
     */
    private fun transition(
        expected: NotificationStatus, next: NotificationStatus,
        now: Instant,
        reason: String? = null
    ): Notification {
        check(status == expected) {
            "transition to $next requires $expected, current=$status"
        }

        return copy(
            status = next,
            updatedAt = now,
            lastTransitionAt = now,
            failureReason = reason,
            uncommittedHistories = uncommittedHistories + NotificationHistory.record(
                notificationId = id,
                fromStatus = status,
                toStatus = next,
                createdAt = now,
                reason = reason,
            ),
        )
    }

    /**
     * 전이 결과 인스턴스를 만든다.
     *
     * 전이해도 바뀌지 않는 식별자/요청 내용/접수 시각은 인자로 받지 않는다.
     */
    private fun copy(
        status: NotificationStatus = this.status,
        failureReason: String? = this.failureReason,
        updatedAt: Instant = this.updatedAt,
        lastTransitionAt: Instant = this.lastTransitionAt,
        dispatchAttempts: Int = this.dispatchAttempts,
        resendCount: Int = this.resendCount,
        claimedAt: Instant? = this.claimedAt,
        claimedBy: String? = this.claimedBy,
        uncommittedHistories: List<NotificationHistory> = this.uncommittedHistories,
    ): Notification {
        return Notification(
            id = id,
            requestId = requestId,
            requester = requester,
            channel = channel,
            recipientId = recipientId,
            message = message,
            origin = origin,
            requestedAt = requestedAt,
            status = status,
            failureReason = failureReason,
            updatedAt = updatedAt,
            lastTransitionAt = lastTransitionAt,
            dispatchAttempts = dispatchAttempts,
            resendCount = resendCount,
            resend = resend,
            claimedAt = claimedAt,
            claimedBy = claimedBy,
            uncommittedHistories = uncommittedHistories,
        )
    }
}
