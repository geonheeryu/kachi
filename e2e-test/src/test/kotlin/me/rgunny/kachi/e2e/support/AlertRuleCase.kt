package me.rgunny.kachi.e2e.support

/** 장애 알람 규칙 하나에 넣는 1분 간격 시계열과, [minute]분에 울려야 하는 알람. */
data class AlertRuleCase(
    val ruleUid: String,
    val situation: String,
    val series: Map<String, String>,
    val minute: Int,

    /** 울려야 하는 알람마다의 label(조용해야 하면 빈 목록). */
    val firing: List<Map<String, String>>
)
