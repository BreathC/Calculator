package com.calc.pvt.tools.engine

import com.calc.pvt.engine.NumberFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class DailyToolsBatch1Test {

    private fun assertBd(expected: String, actual: BigDecimal) {
        assertEquals(
            "Expected $expected, got ${actual.toPlainString()}",
            0,
            BigDecimal(expected).compareTo(actual)
        )
    }

    @Test
    fun gstEngine_exclusiveInclusiveIntraInterAndLargeValues() {
        // Exclusive 18% on 1000 * 2 = 2000 net -> 360 tax (180 CGST + 180 SGST), 2360 grand
        val excl = GstEngine.calculate(
            unitAmount = BigDecimal("1000"),
            gstRatePercent = BigDecimal("18"),
            quantity = BigDecimal("2"),
            isInclusive = false,
            isInterState = false
        )
        assertBd("2000", excl.netAmount)
        assertBd("360", excl.totalTax)
        assertBd("180", excl.cgst)
        assertBd("180", excl.sgst)
        assertBd("0", excl.igst)
        assertBd("2360", excl.grandTotal)

        // Inclusive 18% on 1180 inter-state -> 1000 net, 180 IGST
        val incl = GstEngine.calculate(
            unitAmount = BigDecimal("1180"),
            gstRatePercent = BigDecimal("18"),
            isInclusive = true,
            isInterState = true
        )
        assertBd("1000", incl.netAmount)
        assertBd("180", incl.totalTax)
        assertBd("0", incl.cgst)
        assertBd("180", incl.igst)
        assertBd("1180", incl.grandTotal)

        // 0% GST and large Indian value (10,00,00,000+)
        val large = GstEngine.calculate(BigDecimal("100000000"), BigDecimal("18"))
        assertBd("118000000", large.grandTotal)
        assertEquals("11,80,00,000", NumberFormatter.format(large.grandTotal, indianGrouping = true))

        val zeroPct = GstEngine.calculate(BigDecimal("500"), BigDecimal.ZERO)
        assertBd("500", zeroPct.netAmount)
        assertBd("0", zeroPct.totalTax)
    }

    @Test
    fun discountEngine_0Percent100PercentStackedAndLarge() {
        val zero = DiscountEngine.calculate(BigDecimal("1000"), BigDecimal.ZERO)
        assertBd("1000", zero.finalPrice)
        assertBd("0", zero.totalSavings)
        assertBd("0", zero.effectiveDiscountPercent)

        val full = DiscountEngine.calculate(BigDecimal("1000"), BigDecimal("100"))
        assertBd("0", full.finalPrice)
        assertBd("1000", full.totalSavings)
        assertBd("100", full.effectiveDiscountPercent)

        // Stacked: 20% off + 10% coupon on 1000 -> 720, savings 280, effective 28%
        val stacked = DiscountEngine.calculate(BigDecimal("1000"), BigDecimal("20"), BigDecimal("10"))
        assertBd("720", stacked.finalPrice)
        assertBd("280", stacked.totalSavings)
        assertBd("28", stacked.effectiveDiscountPercent)

        // Large 10,00,00,000+
        val large = DiscountEngine.calculate(BigDecimal("100000000"), BigDecimal("25"))
        assertBd("75000000", large.finalPrice)
        assertBd("25000000", large.totalSavings)
    }

    @Test
    fun emiEngine_standardZeroRateAndPrepaymentPayoff() {
        // 0% interest -> exact principal / months
        val zeroRate = EmiEngine.calculate(BigDecimal("120000"), BigDecimal.ZERO, 12)
        assertBd("10000", zeroRate.monthlyEmi)
        assertBd("0", zeroRate.totalInterest)

        // Standard 10,00,000 at 12% for 12 months
        val std = EmiEngine.calculate(BigDecimal("1000000"), BigDecimal("12"), 12)
        assertTrue(std.monthlyEmi > BigDecimal("88800") && std.monthlyEmi < BigDecimal("88900"))
        assertTrue(std.totalInterest > BigDecimal("66000"))

        // Monthly extra prepayment reduces tenure and saves interest
        val monthlyExtra = EmiEngine.calculate(
            principal = BigDecimal("1000000"),
            annualRatePercent = BigDecimal("10"),
            tenureMonths = 120,
            extraPrepayment = BigDecimal("5000"),
            prepaymentType = EmiEngine.PrepaymentType.MONTHLY_EXTRA
        )
        assertTrue(monthlyExtra.monthsSaved > 20)
        assertTrue(monthlyExtra.interestSaved > BigDecimal("100000"))
        assertTrue(monthlyExtra.effectiveTenureMonths < 120)

        // Lump-sum >= principal pays off immediately with 100% interest saved
        val fullLump = EmiEngine.calculate(
            principal = BigDecimal("500000"),
            annualRatePercent = BigDecimal("9"),
            tenureMonths = 60,
            extraPrepayment = BigDecimal("500000"),
            prepaymentType = EmiEngine.PrepaymentType.LUMP_SUM
        )
        assertEquals(0, fullLump.effectiveTenureMonths)
        assertEquals(60, fullLump.monthsSaved)
        assertBd("0", fullLump.actualInterestWithPrepay)
        assertEquals(0, fullLump.totalInterest.compareTo(fullLump.interestSaved))
    }

    @Test
    fun sipFdEngine_stepUpSipAndFdCompounding() {
        // 0% return, 0% step-up -> exact sum of contributions
        val flatZero = SipFdEngine.calculateStepUpSip(
            monthlyInvestment = BigDecimal("1000"),
            annualStepUpPercent = BigDecimal.ZERO,
            annualReturnPercent = BigDecimal.ZERO,
            years = 2
        )
        assertBd("24000", flatZero.investedAmount)
        assertBd("0", flatZero.estimatedReturns)
        assertBd("24000", flatZero.maturityValue)

        // Step-up 10% for 2 years at 1000/mo: yr1 = 12000, yr2 = 13200 -> 25200 invested
        val stepUp = SipFdEngine.calculateStepUpSip(
            monthlyInvestment = BigDecimal("1000"),
            annualStepUpPercent = BigDecimal("10"),
            annualReturnPercent = BigDecimal("12"),
            years = 2
        )
        assertBd("25200", stepUp.investedAmount)
        assertTrue(stepUp.maturityValue > stepUp.investedAmount)

        // FD Yearly 10% on 10,00,00,000 for 2 years -> 12,10,00,000 & APY == 10%
        val fdYearly = SipFdEngine.calculateFixedDeposit(
            depositAmount = BigDecimal("100000000"),
            annualRatePercent = BigDecimal("10"),
            years = BigDecimal("2"),
            compounding = SipFdEngine.FdCompounding.YEARLY
        )
        assertBd("121000000", fdYearly.maturityValue)
        assertBd("21000000", fdYearly.estimatedReturns)
        assertNotNull(fdYearly.effectiveApyPercent)
        assertBd("10", fdYearly.effectiveApyPercent!!)

        // Quarterly compounding yields higher APY than nominal rate
        val fdQ = SipFdEngine.calculateFixedDeposit(
            depositAmount = BigDecimal("100000"),
            annualRatePercent = BigDecimal("8"),
            years = BigDecimal("1"),
            compounding = SipFdEngine.FdCompounding.QUARTERLY
        )
        assertTrue(fdQ.effectiveApyPercent!! > BigDecimal("8"))
    }

    @Test
    fun profitMarginEngine_standardReverseAnd100PercentGuard() {
        val std = ProfitMarginEngine.calculateStandard(
            costPrice = BigDecimal("500"),
            sellingPrice = BigDecimal("750"),
            quantity = BigDecimal("2"),
            overhead = BigDecimal("100")
        )
        // Total cost = 500*2 + 100 = 1100; Revenue = 1500; Profit = 400
        assertBd("1100", std.totalCost)
        assertBd("1500", std.totalRevenue)
        assertBd("400", std.profit)
        // Margin = 400/1500 * 100 = 26.6667%
        assertTrue(std.marginPercent > BigDecimal("26.66") && std.marginPercent < BigDecimal("26.67"))

        // Reverse: cost 750, target margin 25% -> selling price = 1000
        val rev = ProfitMarginEngine.calculateReverse(
            costPrice = BigDecimal("750"),
            targetMarginPercent = BigDecimal("25")
        )
        assertTrue(rev is ProfitMarginEngine.ProfitResult.Reverse)
        assertBd("1000", (rev as ProfitMarginEngine.ProfitResult.Reverse).requiredUnitSellingPrice)

        // Reverse 100% and negative margin guards -> Error
        val invalid = ProfitMarginEngine.calculateReverse(BigDecimal("500"), BigDecimal("100"))
        assertTrue(invalid is ProfitMarginEngine.ProfitResult.Error)

        val negativeMargin = ProfitMarginEngine.calculateReverse(BigDecimal("500"), BigDecimal("-10"))
        assertTrue(negativeMargin is ProfitMarginEngine.ProfitResult.Error)
    }

    @Test
    fun percentageEngine_allFiveModesAndEdgeCases() {
        val p1 = PercentageEngine.calculate(
            PercentageEngine.PercentageMode.X_PERCENT_OF_Y,
            BigDecimal("15"),
            BigDecimal("200")
        ) as PercentageEngine.PercentageResult.Success
        assertBd("30", p1.primaryValue)

        val p2 = PercentageEngine.calculate(
            PercentageEngine.PercentageMode.X_WHAT_PERCENT_OF_Y,
            BigDecimal("50"),
            BigDecimal("200")
        ) as PercentageEngine.PercentageResult.Success
        assertBd("25", p2.primaryValue)

        val p3 = PercentageEngine.calculate(
            PercentageEngine.PercentageMode.PERCENT_CHANGE,
            BigDecimal("100"),
            BigDecimal("125")
        ) as PercentageEngine.PercentageResult.Success
        assertBd("25", p3.primaryValue)

        val p4 = PercentageEngine.calculate(
            PercentageEngine.PercentageMode.ADD_SUB_PERCENT,
            BigDecimal("20"),
            BigDecimal("100"),
            isDecrease = false
        ) as PercentageEngine.PercentageResult.Success
        assertBd("120", p4.primaryValue)
        assertBd("80", p4.secondaryValue!!)

        // Reverse %: 118 after +18% -> original 100
        val revInc = PercentageEngine.calculate(
            PercentageEngine.PercentageMode.REVERSE_PERCENT,
            BigDecimal("18"),
            BigDecimal("118"),
            isDecrease = false
        ) as PercentageEngine.PercentageResult.Success
        assertBd("100", revInc.primaryValue)

        // Reverse %: 80 after -20% -> original 100
        val revDec = PercentageEngine.calculate(
            PercentageEngine.PercentageMode.REVERSE_PERCENT,
            BigDecimal("20"),
            BigDecimal("80"),
            isDecrease = true
        ) as PercentageEngine.PercentageResult.Success
        assertBd("100", revDec.primaryValue)

        // Reverse 100% decrease -> Error
        val revErr = PercentageEngine.calculate(
            PercentageEngine.PercentageMode.REVERSE_PERCENT,
            BigDecimal("100"),
            BigDecimal("50"),
            isDecrease = true
        )
        assertTrue(revErr is PercentageEngine.PercentageResult.Error)

        // Division by zero in X is ?% of Y
        val zeroBase = PercentageEngine.calculate(
            PercentageEngine.PercentageMode.X_WHAT_PERCENT_OF_Y,
            BigDecimal("10"),
            BigDecimal.ZERO
        )
        assertTrue(zeroBase is PercentageEngine.PercentageResult.Error)
    }

    @Test
    fun emiAndSipFd_extremeRatesDoNotThrowOverflowOrNaN() {
        val emiHugeRate = EmiEngine.calculate(
            principal = BigDecimal("1000000"),
            annualRatePercent = BigDecimal("999999999999"),
            tenureMonths = 600
        )
        assertTrue(emiHugeRate.monthlyEmi > BigDecimal.ZERO)

        val fdHugeRate = SipFdEngine.calculateFixedDeposit(
            depositAmount = BigDecimal("100000"),
            annualRatePercent = BigDecimal("50000"),
            years = BigDecimal("99.5"),
            compounding = SipFdEngine.FdCompounding.QUARTERLY
        )
        assertTrue(fdHugeRate.maturityValue > BigDecimal("100000"))

        val sipHugeRate = SipFdEngine.calculateStepUpSip(
            monthlyInvestment = BigDecimal("5000"),
            annualStepUpPercent = BigDecimal("50000"),
            annualReturnPercent = BigDecimal("50000"),
            years = 60
        )
        assertTrue(sipHugeRate.maturityValue > BigDecimal.ZERO)
    }

    @Test
    fun blankAndZeroInputs_neverThrowExceptionsAcrossBatch1Engines() {
        val gst = GstEngine.calculate(BigDecimal.ZERO, BigDecimal("18"), BigDecimal.ONE)
        assertBd("0", gst.grandTotal)

        val disc = DiscountEngine.calculate(BigDecimal.ZERO, BigDecimal("20"), BigDecimal.ZERO)
        assertBd("0", disc.finalPrice)

        val emi = EmiEngine.calculate(BigDecimal.ZERO, BigDecimal.ZERO, 12)
        assertBd("0", emi.monthlyEmi)

        val sip = SipFdEngine.calculateStepUpSip(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 1)
        assertBd("0", sip.maturityValue)

        val fd = SipFdEngine.calculateFixedDeposit(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ONE)
        assertBd("0", fd.maturityValue)

        val pmStd = ProfitMarginEngine.calculateStandard(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ONE)
        assertBd("0", pmStd.profit)

        val pmRev = ProfitMarginEngine.calculateReverse(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ONE)
        assertTrue(pmRev is ProfitMarginEngine.ProfitResult.Reverse)
        assertBd("0", (pmRev as ProfitMarginEngine.ProfitResult.Reverse).requiredUnitSellingPrice)

        for (mode in PercentageEngine.PercentageMode.entries) {
            val res = PercentageEngine.calculate(mode, BigDecimal.ZERO, BigDecimal.ZERO)
            assertTrue(
                res is PercentageEngine.PercentageResult.Success ||
                    res is PercentageEngine.PercentageResult.Error
            )
        }
    }
}
