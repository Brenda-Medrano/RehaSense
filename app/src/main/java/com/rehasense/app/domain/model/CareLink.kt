package com.rehasense.app.domain.model

enum class CareLinkStatus { PENDING, ACTIVE, DECLINED }

data class CareLink(
    val patientUid: String,
    val therapistUid: String,
    val status: CareLinkStatus
)
