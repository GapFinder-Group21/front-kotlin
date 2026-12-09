package co.gapfinder.mobile.data

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.os.Looper
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * Posición del estudiante mientras camina hacia una mesa (brújula, Sprint 2). GeoProbe da una sola
 * posición; aquí se piden actualizaciones cada [intervalMs] mientras la pantalla las recoja.
 * Quien la use debe revisar antes GeoProbe.isReady() (permiso + GPS encendido).
 */
object LiveLocation {
    @SuppressLint("MissingPermission")
    fun updates(context: Context, intervalMs: Long = 2_000): Flow<Location> = callbackFlow {
        val client = LocationServices.getFusedLocationProviderClient(context.applicationContext)
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
            .setMinUpdateIntervalMillis(intervalMs / 2)
            .build()
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { trySend(it) }
            }
        }
        try {
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
        } catch (e: SecurityException) {
            // Se quitó el permiso justo ahora: el flow termina con el error y la pantalla lo muestra
            close(e)
        }
        awaitClose { client.removeLocationUpdates(callback) }
    }
}
