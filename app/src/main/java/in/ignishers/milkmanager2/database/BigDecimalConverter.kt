package `in`.ignishers.milkmanager2.database

import androidx.room.TypeConverter
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Normalizes a [BigDecimal] to at most [maxScale] decimal places using [RoundingMode.HALF_UP],
 * eliminating IEEE-754 floating-point artifacts (e.g., 2499.999999999999998 -> 2500,
 * 25.310000000000002 -> 25.31) and avoiding scientific notation.
 */
fun BigDecimal.cleanDecimal(maxScale: Int = 2): BigDecimal {
    val rounded = this.setScale(maxScale, RoundingMode.HALF_UP).stripTrailingZeros()
    return when {
        rounded.compareTo(BigDecimal.ZERO) == 0 -> BigDecimal.ZERO
        rounded.scale() < 0 -> rounded.setScale(0)
        else -> rounded
    }
}

/**
 * Formats a [BigDecimal] cleanly as a plain string with at most [maxScale] decimal places.
 */
fun BigDecimal.toCleanString(maxScale: Int = 2): String {
    return this.cleanDecimal(maxScale).toPlainString()
}

/**
 * Room [TypeConverter] for converting between [BigDecimal] and SQLite [Double] representation.
 *
 * Facilitates persistence of financial amounts, due balances, and milk quantities
 * in the database while retaining precision in memory.
 */
class BigDecimalConverter {
    /**
     * Converts a database [Double] column value to a [BigDecimal] domain object,
     * rounding to 2 decimal places to prevent SQLite REAL floating-point drift.
     *
     * @param value The primitive double stored in SQLite, or null.
     * @return The corresponding normalized [BigDecimal] instance, or null if the input was null.
     */
    @TypeConverter
    fun fromDouble(value: Double?): BigDecimal? {
        return value?.let {
            if (it.isNaN() || it.isInfinite()) BigDecimal.ZERO
            else BigDecimal.valueOf(it).cleanDecimal(2)
        }
    }

    /**
     * Converts a [BigDecimal] domain object into a [Double] suitable for SQLite storage.
     *
     * @param bigDecimal The precision numeric value, or null.
     * @return The equivalent [Double] representation, or null if the input was null.
     */
    @TypeConverter
    fun toDouble(bigDecimal: BigDecimal?): Double? {
        return bigDecimal?.setScale(2, RoundingMode.HALF_UP)?.toDouble()
    }
}

