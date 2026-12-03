package io.github.trietphm.geostamp

import android.location.Location
import android.text.format.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Everything that gets printed onto a photo. */
data class StampInfo(
    val time: Long,
    val location: Location?,
    val address: String?,
    val note: String,
    /** Shown instead of the address when there is no fix yet, e.g. "Locating…". */
    val status: String?,
) {
    fun timeText(): String = DateFormat.format("HH:mm", Date(time)).toString()

    fun dateText(): String {
        val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), "ddMMyyyy")
        return DateFormat.format(pattern, Date(time)).toString()
    }

    fun weekdayText(): String = DateFormat.format("EEEE", Date(time)).toString()

    fun placeText(): String = address ?: status ?: ""

    fun coordinatesText(): String? {
        val loc = location ?: return null
        val lat = String.format(Locale.US, "%.6f°%s", abs(loc.latitude), if (loc.latitude >= 0) "N" else "S")
        val lng = String.format(Locale.US, "%.6f°%s", abs(loc.longitude), if (loc.longitude >= 0) "E" else "W")
        return "$lat  $lng"
    }

    fun detailsText(): String? {
        val loc = location ?: return null
        val parts = buildList {
            if (loc.hasAltitude()) add("Alt ${loc.altitude.roundToInt()} m")
            if (loc.hasAccuracy()) add("Accuracy ±${loc.accuracy.roundToInt()} m")
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString("   ")
    }
}
