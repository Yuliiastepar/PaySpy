package sk.payspy.domain

import java.util.Locale

/** trim() + lowercase(Locale.ROOT). Nothing else (case and edge whitespace only). */
fun merchantKey(merchant: String): String = merchant.trim().lowercase(Locale.ROOT)
