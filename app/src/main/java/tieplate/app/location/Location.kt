package tieplate.app.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import tieplate.core.lrs.GeoPoint
import tieplate.core.lrs.LinearReferencer
import tieplate.core.units.Milepost

/** A position fix. */
data class Fix(
    val point: GeoPoint,
    val accuracyMeters: Float?,
    val speedMph: Float?,
    val timeMillis: Long,
    val simulated: Boolean = false,
)

/**
 * GPS fixes from the platform LocationManager. Tieplate uses the GPS provider
 * directly, with no Google Play services, so it works on any Android device
 * and in a hi-rail truck far from cell coverage.
 */
class GpsLocationSource(
    private val context: Context,
) {
    @SuppressLint("MissingPermission")
    fun fixes(): Flow<Fix> =
        callbackFlow {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val listener =
                LocationListener { loc ->
                    trySend(
                        Fix(
                            GeoPoint(loc.latitude, loc.longitude),
                            if (loc.hasAccuracy()) loc.accuracy else null,
                            if (loc.hasSpeed()) loc.speed * 2.23694f else null,
                            loc.time,
                        ),
                    )
                }
            val providers =
                listOf(
                    LocationManager.GPS_PROVIDER,
                    LocationManager.NETWORK_PROVIDER,
                ).filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
            try {
                providers.forEach { lm.requestLocationUpdates(it, 1000L, 0f, listener, Looper.getMainLooper()) }
                providers.firstNotNullOfOrNull { lm.getLastKnownLocation(it) }?.let { listener.onLocationChanged(it) }
            } catch (_: SecurityException) {
                close()
            }
            awaitClose { lm.removeUpdates(listener) }
        }
}

/**
 * A simulated hi-rail run along a line at a steady speed, for the demo and for
 * training: the app shows the milepost exactly as it would from GPS.
 */
class SimulatedRun(
    private val line: LinearReferencer,
    private val startMp: Milepost,
    private val mph: Double = 20.0,
    private val tickMillis: Long = 1000,
) {
    fun fixes(): Flow<Fix> =
        flow {
            var d = line.distanceAt(startMp)
            var dir = 1
            while (true) {
                emit(Fix(line.pointAtDistance(d), 4f, mph.toFloat(), System.currentTimeMillis(), simulated = true))
                delay(tickMillis)
                d += dir * mph * 0.44704 * tickMillis / 1000.0
                if (d >= line.lengthMeters || d <= 0) dir = -dir
            }
        }
}
