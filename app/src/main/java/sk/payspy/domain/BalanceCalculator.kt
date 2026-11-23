package sk.payspy.domain

data class CardFlows(
    val incomeMinor: Long,          // sum of INCOME snapshots in card currency
    val expenseMinor: Long,         // sum of EXPENSE snapshots in card currency
    val transferOutMinor: Long,     // sum of amount_minor where the card is the source
    val transferInMinor: Long,      // sum of transfer_amount_minor where the card is the target
    val rowsWithoutRate: Int,       // income/expense rows whose card-currency snapshot is NULL
    val convertedRows: Int,         // counted income/expense rows whose original currency differs from the card's ("~", D15)
)

object BalanceCalculator {
    fun balance(initialMinor: Long, f: CardFlows): Long =
        initialMinor + f.incomeMinor - f.expenseMinor - f.transferOutMinor + f.transferInMinor
}
