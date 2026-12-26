package me.rgunny.kachi.experiments.notificationdbaccess

/** 부하 코루틴이 되풀이하는 작업. */
interface Workload {

    /**
     * 작업을 한 번 하는 함수.
     *
     * 준비한 행을 다 써서 더 할 일이 없으면 `false`다.
     */
    suspend fun executeOnce(recorder: WorkerRecorder): Boolean

    /** 호출자가 성공으로 받은 상태 전이 수를 이력의 `from>to` 이름으로 돌려주는 함수. */
    fun observedTransitions(): Map<String, Long>
}
