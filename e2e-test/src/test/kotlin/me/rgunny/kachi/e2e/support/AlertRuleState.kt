package me.rgunny.kachi.e2e.support

/** 장애 알람 규칙 하나의 마지막 평가 결과. */
data class AlertRuleState(val title: String, val evaluated: Boolean, val health: String, val error: String)
