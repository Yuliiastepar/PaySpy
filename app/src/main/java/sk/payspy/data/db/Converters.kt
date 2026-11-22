package sk.payspy.data.db

import androidx.room.TypeConverter
import java.time.LocalDate
import sk.payspy.domain.CategoryKind
import sk.payspy.domain.Currency
import sk.payspy.domain.TxSource
import sk.payspy.domain.TxType

/** Enums are stored as TEXT (name); LocalDate as ISO yyyy-MM-dd (section 4.1). */
class Converters {
    @TypeConverter fun currencyToString(v: Currency?): String? = v?.name
    @TypeConverter fun stringToCurrency(v: String?): Currency? = v?.let { Currency.valueOf(it) }

    @TypeConverter fun txTypeToString(v: TxType?): String? = v?.name
    @TypeConverter fun stringToTxType(v: String?): TxType? = v?.let { TxType.valueOf(it) }

    @TypeConverter fun txSourceToString(v: TxSource?): String? = v?.name
    @TypeConverter fun stringToTxSource(v: String?): TxSource? = v?.let { TxSource.valueOf(it) }

    @TypeConverter fun kindToString(v: CategoryKind?): String? = v?.name
    @TypeConverter fun stringToKind(v: String?): CategoryKind? = v?.let { CategoryKind.valueOf(it) }

    @TypeConverter fun dateToString(v: LocalDate?): String? = v?.toString()
    @TypeConverter fun stringToDate(v: String?): LocalDate? = v?.let { LocalDate.parse(it) }
}
