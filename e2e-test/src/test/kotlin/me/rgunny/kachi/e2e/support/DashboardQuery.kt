package me.rgunny.kachi.e2e.support

/** Grafana 화면의 패널이 Prometheus에 보내는 조회식 하나. */
data class DashboardQuery(

    /** 화면과 패널의 제목(예: `Kachi 수집 / 수집 실행 결과`). */
    val panel: String,
    val expression: String
)
