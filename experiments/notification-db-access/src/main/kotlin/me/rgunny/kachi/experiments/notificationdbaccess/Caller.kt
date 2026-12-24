package me.rgunny.kachi.experiments.notificationdbaccess

/** 저장소를 부르는 쪽의 실행 방식. */
enum class Caller(val label: String) {
    /** `Dispatchers.Default`의 코루틴. */
    COROUTINE("coroutine"),

    /** 작업마다 `runBlocking`을 여는 전용 platform thread(worker의 Kafka listener와 같은 방식). */
    LISTENER("listener"),
}
