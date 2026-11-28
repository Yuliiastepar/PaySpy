package sk.payspy.domain

enum class Currency { EUR, UAH }
enum class TxType { EXPENSE, INCOME, TRANSFER, UNRECOGNIZED, ADJUSTMENT }   // ADJUSTMENT: design 1.4, D17
enum class TxSource { NOTIFICATION, MANUAL }
enum class CategoryKind { EXPENSE, INCOME }
