package sk.payspy.domain

data class Rule(val id: Long, val pattern: String, val categoryId: Long)

object CategoryMatcher {
    /** Longest pattern contained in [merchantKey] wins; ties go to the lowest id; none -> null (5.1, 6.4). */
    fun match(merchantKey: String, rules: List<Rule>): Long? =
        rules.filter { it.pattern.isNotEmpty() && merchantKey.contains(it.pattern) }
            .sortedWith(compareByDescending<Rule> { it.pattern.length }.thenBy { it.id })
            .firstOrNull()?.categoryId
}
