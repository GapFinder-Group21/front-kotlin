package co.gapfinder.mobile.foundation

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import co.gapfinder.mobile.domain.Bearing
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow

/** Hacia dónde apunta la parte de arriba del teléfono, en grados desde el norte magnético (0 a 360). */
data class HeadingReading(
    val degrees: Double,
    /** false cuando Android dice que la brújula está mal calibrada (hay que mover el teléfono en forma de 8). */
    val reliable: Boolean,
)

/** Qué sensor da la orientación en este teléfono. */
enum class HeadingSource { RotationVector, AccelerometerAndMagnetometer, None }

/**
 * Brújula del teléfono (sensor de la funcionalidad "Guide me to the table", Sprint 2, Nicolás Godoy).
 * Usa el sensor de vector de rotación, que Android ya calcula juntando acelerómetro, magnetómetro y giroscopio.
 * Si el teléfono no lo tiene, usa acelerómetro + magnetómetro; si tampoco, [source] es None y la pantalla
 * guía solo con la distancia y el punto cardinal (degradación elegante).
 */
class HeadingSensor(context: Context) {
    private val manager = context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val rotation: Sensor? = manager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val accelerometer: Sensor? = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val magnetometer: Sensor? = manager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    val source: HeadingSource = when {
        rotation != null -> HeadingSource.RotationVector
        accelerometer != null && magnetometer != null -> HeadingSource.AccelerometerAndMagnetometer
        else -> HeadingSource.None
    }

    /**
     * Lecturas de la brújula mientras alguien las recoja. callbackFlow registra el listener al empezar a
     * recoger y lo quita en awaitClose, así el sensor no gasta batería cuando la pantalla se cierra.
     */
    fun readings(): Flow<HeadingReading> {
        val sensors = manager ?: return emptyFlow()
        return when (source) {
            HeadingSource.RotationVector -> rotationReadings(sensors, rotation!!)
            HeadingSource.AccelerometerAndMagnetometer -> fusedReadings(sensors, accelerometer!!, magnetometer!!)
            HeadingSource.None -> emptyFlow()
        }
    }

    private fun rotationReadings(sensors: SensorManager, sensor: Sensor): Flow<HeadingReading> = callbackFlow {
        val matrix = FloatArray(9)
        val orientation = FloatArray(3)
        var accuracy = SensorManager.SENSOR_STATUS_ACCURACY_HIGH
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(matrix, event.values)
                SensorManager.getOrientation(matrix, orientation)
                trySend(HeadingReading(azimuth(orientation), accuracy >= SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM))
            }

            override fun onAccuracyChanged(sensor: Sensor, newAccuracy: Int) {
                accuracy = newAccuracy
            }
        }
        sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        awaitClose { sensors.unregisterListener(listener) }
    }

    private fun fusedReadings(sensors: SensorManager, accel: Sensor, magnet: Sensor): Flow<HeadingReading> = callbackFlow {
        val gravity = FloatArray(3)
        val field = FloatArray(3)
        var hasGravity = false
        var hasField = false
        var accuracy = SensorManager.SENSOR_STATUS_ACCURACY_HIGH
        val matrix = FloatArray(9)
        val orientation = FloatArray(3)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                when (event.sensor.type) {
                    Sensor.TYPE_ACCELEROMETER -> { event.values.copyInto(gravity, endIndex = 3); hasGravity = true }
                    Sensor.TYPE_MAGNETIC_FIELD -> { event.values.copyInto(field, endIndex = 3); hasField = true }
                }
                if (hasGravity && hasField && SensorManager.getRotationMatrix(matrix, null, gravity, field)) {
                    SensorManager.getOrientation(matrix, orientation)
                    trySend(HeadingReading(azimuth(orientation), accuracy >= SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM))
                }
            }

            override fun onAccuracyChanged(sensor: Sensor, newAccuracy: Int) {
                if (sensor.type == Sensor.TYPE_MAGNETIC_FIELD) accuracy = newAccuracy
            }
        }
        sensors.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI)
        sensors.registerListener(listener, magnet, SensorManager.SENSOR_DELAY_UI)
        awaitClose { sensors.unregisterListener(listener) }
    }

    // orientation[0] es el azimut en radianes (-π a π); se pasa a grados de 0 a 360
    private fun azimuth(orientation: FloatArray): Double = Bearing.normalize(Math.toDegrees(orientation[0].toDouble()))

    companion object {
        /**
         * Grados entre el norte magnético y el norte verdadero en ese punto (en Bogotá, unos 7° al oeste).
         * Se suma al azimut magnético para comparar con el rumbo al edificio, que es desde el norte verdadero.
         */
        fun declination(latitude: Double, longitude: Double, altitudeMeters: Double): Double =
            GeomagneticField(latitude.toFloat(), longitude.toFloat(), altitudeMeters.toFloat(), System.currentTimeMillis())
                .declination.toDouble()
    }
}
