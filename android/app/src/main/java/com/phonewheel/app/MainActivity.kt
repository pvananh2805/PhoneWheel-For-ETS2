package com.phonewheel.app

import android.content.Context
import android.content.SharedPreferences
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.Locale

class MainActivity : ComponentActivity(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private var rotationVectorSensor: Sensor? = null

    // Preferences to store IP and Port
    private lateinit var sharedPreferences: SharedPreferences

    // Sensor state
    private var qCalibInvW = 1.0f
    private var qCalibInvX = 0.0f
    private var qCalibInvY = 0.0f
    private var qCalibInvZ = 0.0f
    private var isCalibrated = false

    private var thetaPrev = 0.0f
    private var cumulativeAngle = 0.0f
    private var lastSentAngle = 0.0f

    // Atomic states for UDP sending
    @Volatile
    var gasPressed = false
    @Volatile
    var brakePressed = false

    // State for UI display
    private var angleDisplayState = mutableFloatStateOf(0f)
    private var connectionState = mutableStateOf(false)

    // Vibration variables
    private lateinit var vibrator: Vibrator
    private var hasVibratedAtBoundary = false

    // UDP parameters
    private var targetIp = "192.168.1.100"
    private var targetPort = 5005
    private var udpJob: Job? = null
    private val activityScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        sharedPreferences = getSharedPreferences("PhoneWheelPrefs", Context.MODE_PRIVATE)
        targetIp = sharedPreferences.getString("ip", "192.168.1.100") ?: "192.168.1.100"
        targetPort = sharedPreferences.getInt("port", 5005)

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        rotationVectorSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

        if (rotationVectorSensor == null) {
            android.widget.Toast.makeText(
                this,
                "Cảm biến Rotation Vector (Vô lăng) không khả dụng trên điện thoại này!",
                android.widget.Toast.LENGTH_LONG
            ).show()
        }

        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vibratorManager = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vibratorManager.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }

        setContent {
            var ipInput by remember { mutableStateOf(targetIp) }
            var portInput by remember { mutableStateOf(targetPort.toString()) }
            val isConnected by connectionState
            val angleDisplay by angleDisplayState

            // Back button handling: Disconnects if currently connected
            BackHandler(enabled = isConnected) {
                disconnect()
            }

            if (!isConnected) {
                // Settings & Calibration Screen
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF1E1E1E))
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "PhoneWheel Configuration",
                        fontSize = 24.sp,
                        color = Color.White,
                        modifier = Modifier.padding(bottom = 24.dp)
                    )

                    OutlinedTextField(
                        value = ipInput,
                        onValueChange = { ipInput = it },
                        label = { Text("Receiver IP Address") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = Color.Gray,
                            focusedLabelColor = MaterialTheme.colorScheme.primary,
                            unfocusedLabelColor = Color.Gray
                        ),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
                    )

                    OutlinedTextField(
                        value = portInput,
                        onValueChange = { portInput = it },
                        label = { Text("UDP Port") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = Color.Gray,
                            focusedLabelColor = MaterialTheme.colorScheme.primary,
                            unfocusedLabelColor = Color.Gray
                        ),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Button(
                            onClick = { calibrate() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Calibrate")
                        }

                        Button(
                            onClick = {
                                targetIp = ipInput.trim()
                                targetPort = portInput.toIntOrNull() ?: 5005
                                sharedPreferences.edit()
                                    .putString("ip", targetIp)
                                    .putInt("port", targetPort)
                                    .apply()
                                connect()
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Connect")
                        }
                    }

                    Spacer(modifier = Modifier.height(24.dp))
                    Text(
                        text = String.format(Locale.US, "Current Angle: %.1f°", angleDisplay),
                        fontSize = 18.sp,
                        color = Color.LightGray
                    )
                }
            } else {
                // Connected screen: Completely black
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                ) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        // Left half: Brake (S)
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight(1f)
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        awaitFirstDown()
                                        brakePressed = true
                                        waitForUpOrCancellation()
                                        brakePressed = false
                                    }
                                }
                        )

                        // Right half: Gas (W)
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight(1f)
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        awaitFirstDown()
                                        gasPressed = true
                                        waitForUpOrCancellation()
                                        gasPressed = false
                                    }
                                }
                        )
                    }

                    // Invisible double tap area at the top center to go back, in case back button isn't available
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth(0.4f)
                            .height(80.dp)
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        disconnect()
                                    }
                                )
                            }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        rotationVectorSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_FASTEST)
        }
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)
    }

    override fun onDestroy() {
        super.onDestroy()
        disconnect()
        activityScope.cancel()
    }

    private fun calibrate() {
        isCalibrated = false
    }

    private fun connect() {
        connectionState.value = true
        // Start UDP Sending thread
        udpJob = activityScope.launch(Dispatchers.IO) {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket()
                val address = InetAddress.getByName(targetIp)
                
                // 120Hz Loop (approx 8.33ms delay)
                while (isActive && connectionState.value) {
                    val startTime = System.currentTimeMillis()
                    
                    // Calculate steering delta since last package sent
                    val current = cumulativeAngle
                    val steerDelta = current - lastSentAngle
                    lastSentAngle = current

                    // UDP JSON payload
                    val payload = String.format(
                        Locale.US,
                        "{\"steer\":%.4f,\"gas\":%b,\"brake\":%b}",
                        steerDelta,
                        gasPressed,
                        brakePressed
                    )
                    
                    val bytes = payload.toByteArray()
                    val packet = DatagramPacket(bytes, bytes.size, address, targetPort)
                    socket.send(packet)

                    val elapsed = System.currentTimeMillis() - startTime
                    val sleepTime = 8 - elapsed
                    if (sleepTime > 0) {
                        delay(sleepTime)
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    connectionState.value = false
                }
            } finally {
                socket?.close()
            }
        }
    }

    private fun disconnect() {
        connectionState.value = false
        udpJob?.cancel()
        udpJob = null
        gasPressed = false
        brakePressed = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
            val q = event.values.clone()
            
            // Reconstruct w component if necessary
            val qW = if (q.size >= 4) q[3] else {
                val sumSq = q[0] * q[0] + q[1] * q[1] + q[2] * q[2]
                if (sumSq >= 1.0f) 0.0f else Math.sqrt(1.0 - sumSq).toFloat()
            }
            val qX = q[0]
            val qY = q[1]
            val qZ = q[2]

            // Perform Calibration if requested
            if (!isCalibrated) {
                // Conjugate of current quaternion becomes qCalibInv
                qCalibInvW = qW
                qCalibInvX = -qX
                qCalibInvY = -qY
                qCalibInvZ = -qZ
                isCalibrated = true
                
                thetaPrev = 0f
                cumulativeAngle = 0f
                lastSentAngle = 0f
                return
            }

            // Relative quaternion: q_rel = qCalibInv * q_t
            val rW = qCalibInvW * qW - qCalibInvX * qX - qCalibInvY * qY - qCalibInvZ * qZ
            val rX = qCalibInvW * qX + qCalibInvX * qW + qCalibInvY * qZ - qCalibInvZ * qY
            val rY = qCalibInvW * qY - qCalibInvX * qZ + qCalibInvY * qW + qCalibInvZ * qX
            val rZ = qCalibInvW * qZ + qCalibInvX * qY - qCalibInvY * qX + qCalibInvZ * qW

            // Swing-twist decomposition around local Z-axis (screen normal)
            // Twist part: q_twist = (rW, 0, 0, rZ) / sqrt(rW^2 + rZ^2)
            val magnitude = Math.sqrt((rW * rW + rZ * rZ).toDouble()).toFloat()
            if (magnitude >= 0.001f) {
                val tw = rW / magnitude
                val tz = rZ / magnitude
                
                // Angle of Z-twist is 2 * atan2(tz, tw)
                val angleRad = 2.0f * Math.atan2(tz.toDouble(), tw.toDouble()).toFloat()
                var angleDeg = Math.toDegrees(angleRad.toDouble()).toFloat()

                // Unwrap angle to support infinite rotation (> 180 degrees)
                var delta = angleDeg - thetaPrev
                if (delta > 180f) {
                    delta -= 360f
                } else if (delta < -180f) {
                    delta += 360f
                }
                
                thetaPrev = angleDeg
                cumulativeAngle += delta
                
                angleDisplayState.floatValue = cumulativeAngle

                // Haptic feedback at boundary limits (e.g. wrist limit approx 90 degrees)
                val absAngle = Math.abs(cumulativeAngle)
                if (absAngle >= 90.0f) {
                    if (!hasVibratedAtBoundary) {
                        triggerVibration()
                        hasVibratedAtBoundary = true
                    }
                } else if (absAngle < 85.0f) {
                    // Reset vibration check with 5 degrees hysteresis
                    hasVibratedAtBoundary = false
                }
            }
        }
    }

    private fun triggerVibration() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(50, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(50)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // Not used
    }
}
