package me.rgunny.kachi.notification.exception

/** 같은 requestId를 먼저 저장하던 접수가 아직 끝나지 않아 결과를 돌려줄 수 없을 때의 예외. */
class NotificationRequestInProgressException(
    val requestId: String,
) : NotificationException(
    errorCode = NotificationErrorCode.REQUEST_IN_PROGRESS,
    message = "notification request is in progress. requestId=$requestId",
)
