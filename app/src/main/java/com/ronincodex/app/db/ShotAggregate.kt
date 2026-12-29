package com.ronincodex.app.db

data class ShotAggregate(
    val weapon: String,
    val bodyPart: String,
    val shots: Int,
    val avgDamage: Double,
    val minDamage: Int,
    val maxDamage: Int
)
