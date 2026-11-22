package sk.payspy.domain

import java.math.BigDecimal
import java.math.RoundingMode

data class Snapshots(val eurMinor: Long?, val uahMinor: Long?)

object MoneyMath {
    /** n >= 0, d > 0. Round half up. Uses BigDecimal internally (no overflow). */
    fun divHalfUp(n: Long, d: Long): Long {
        require(n >= 0) { "n must be >= 0" }
        require(d > 0) { "d must be > 0" }
        return divBig(BigDecimal(n), d)
    }

    fun uahToEur(uahMinor: Long, rateX10000: Long): Long =
        divBig(BigDecimal(uahMinor).multiply(BigDecimal(10_000)), rateX10000)

    fun eurToUah(eurMinor: Long, rateX10000: Long): Long =
        divBig(BigDecimal(eurMinor).multiply(BigDecimal(rateX10000)), 10_000)

    /** Snapshots for an original amount; the missing side is null when rate is null. */
    fun snapshots(amountMinor: Long, currency: Currency, rateX10000: Long?): Snapshots =
        when (currency) {
            Currency.EUR -> Snapshots(amountMinor, rateX10000?.let { eurToUah(amountMinor, it) })
            Currency.UAH -> Snapshots(rateX10000?.let { uahToEur(amountMinor, it) }, amountMinor)
        }

    private fun divBig(n: BigDecimal, d: Long): Long {
        require(n.signum() >= 0) { "amount must be >= 0" }
        require(d > 0) { "divisor/rate must be > 0" }
        return n.divide(BigDecimal(d), 0, RoundingMode.HALF_UP).longValueExact()
    }
}
