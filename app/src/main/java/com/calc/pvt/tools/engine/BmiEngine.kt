package com.calc.pvt.tools.engine

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Pure-Kotlin BigDecimal BMI calculator supporting Metric (`kg`, `cm`) and Imperial
 * (`lb`, `ft` + `in`), 4 clinical zones, and healthy weight range calculation.
 */
object BmiEngine {

    private val MC = MathContext.DECIMAL128
    private val ONE_HUNDRED = BigDecimal("100")
    private val TWELVE = BigDecimal("12")
    private val INCH_TO_METER = BigDecimal("0.0254")
    private val LB_TO_KG = BigDecimal("0.45359237")
    private val NORMAL_MIN_BMI = BigDecimal("18.5")
    private val NORMAL_MAX_BMI = BigDecimal("24.9")
    private val OVERWEIGHT_MIN_BMI = BigDecimal("25.0")
    private val OBESE_MIN_BMI = BigDecimal("30.0")

    enum class BmiZone(val label: String) {
        UNDERWEIGHT("Underweight"),
        NORMAL("Normal"),
        OVERWEIGHT("Overweight"),
        OBESE("Obese")
    }

    sealed class BmiResult {
        data class Success(
            val bmi: BigDecimal,
            val zone: BmiZone,
            val healthyMinKg: BigDecimal,
            val healthyMaxKg: BigDecimal,
            val healthyMinLb: BigDecimal,
            val healthyMaxLb: BigDecimal
        ) : BmiResult()

        data class Error(val message: String) : BmiResult()
    }

    fun calculateMetric(weightKg: BigDecimal, heightCm: BigDecimal): BmiResult {
        if (weightKg.signum() <= 0 || heightCm.signum() <= 0) {
            return BmiResult.Error("Enter positive weight and height")
        }
        val heightMeters = heightCm.divide(ONE_HUNDRED, MC)
        return computeFromSi(weightKg, heightMeters)
    }

    fun calculateImperial(weightLb: BigDecimal, feet: BigDecimal, inches: BigDecimal): BmiResult {
        val totalInches = feet.multiply(TWELVE, MC).add(inches, MC)
        if (weightLb.signum() <= 0 || totalInches.signum() <= 0) {
            return BmiResult.Error("Enter positive weight and height")
        }
        val weightKg = weightLb.multiply(LB_TO_KG, MC)
        val heightMeters = totalInches.multiply(INCH_TO_METER, MC)
        return computeFromSi(weightKg, heightMeters)
    }

    private fun computeFromSi(weightKg: BigDecimal, heightMeters: BigDecimal): BmiResult {
        val hSq = heightMeters.multiply(heightMeters, MC)
        if (hSq.compareTo(BigDecimal.ZERO) <= 0) {
            return BmiResult.Error("Invalid height")
        }
        val bmiRaw = weightKg.divide(hSq, MC)
        val bmiRounded = bmiRaw.setScale(1, RoundingMode.HALF_UP)

        val zone = classifyZone(bmiRounded)
        val minKg = NORMAL_MIN_BMI.multiply(hSq, MC)
        val maxKg = NORMAL_MAX_BMI.multiply(hSq, MC)
        val minLb = minKg.divide(LB_TO_KG, MC)
        val maxLb = maxKg.divide(LB_TO_KG, MC)

        return BmiResult.Success(
            bmi = bmiRounded,
            zone = zone,
            healthyMinKg = minKg.setScale(1, RoundingMode.HALF_UP),
            healthyMaxKg = maxKg.setScale(1, RoundingMode.HALF_UP),
            healthyMinLb = minLb.setScale(1, RoundingMode.HALF_UP),
            healthyMaxLb = maxLb.setScale(1, RoundingMode.HALF_UP)
        )
    }

    fun classifyZone(bmi: BigDecimal): BmiZone {
        return when {
            bmi < NORMAL_MIN_BMI -> BmiZone.UNDERWEIGHT
            bmi < OVERWEIGHT_MIN_BMI -> BmiZone.NORMAL
            bmi < OBESE_MIN_BMI -> BmiZone.OVERWEIGHT
            else -> BmiZone.OBESE
        }
    }
}
