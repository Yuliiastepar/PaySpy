package sk.payspy.capture

/** Only notifications from these packages are ever read (F1-04). Debug builds add com.android.shell for adb tests. */
object AllowedPackages {
    const val GOOGLE_WALLET = "com.google.android.apps.walletnfcrel"
    val ALL: Set<String> = setOf(GOOGLE_WALLET) + BuildTypePackages.EXTRA
}
