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
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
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
    private var accelerometerSensor: Sensor? = null
    private var useAccelerometer = false
    private var lastRotationVectorTime = 0L
    private var accelCalibAngle = 0.0f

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
        accelerometerSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        if (rotationVectorSensor == null) {
            android.widget.Toast.makeText(
                this,
                "Cảm biến Rotation Vector không khả dụng. Sử dụng cảm biến gia tốc làm dự phòng!",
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
                var isBlackoutMode by remember { mutableStateOf(false) }
                var isGasPressedUI by remember { mutableStateOf(false) }
                var isBrakePressedUI by remember { mutableStateOf(false) }

                if (isBlackoutMode) {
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

                        // Exit blackout button at top center
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(8.dp)
                                .background(Color.White.copy(alpha = 0.05f), shape = MaterialTheme.shapes.small)
                                .pointerInput(Unit) {
                                    detectTapGestures(
                                        onTap = { isBlackoutMode = false }
                                    )
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("Show Dashboard", color = Color.Gray.copy(alpha = 0.4f), fontSize = 10.sp)
                        }
                    }
                } else {
                    // Beautiful Dashboard UI
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF0F0F10))
                    ) {
                        // Background visuals/Layout
                        Row(modifier = Modifier.fillMaxSize()) {
                            // Left Pedal Area (Brake)
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .weight(1f)
                                    .padding(24.dp)
                                    .background(
                                        color = if (isBrakePressedUI) Color(0x33FF5252) else Color(0x0AFFFFFF),
                                        shape = MaterialTheme.shapes.medium
                                    )
                                    .pointerInput(Unit) {
                                        awaitEachGesture {
                                            awaitFirstDown()
                                            brakePressed = true
                                            isBrakePressedUI = true
                                            waitForUpOrCancellation()
                                            brakePressed = false
                                            isBrakePressedUI = false
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = "BRAKE",
                                        fontSize = 24.sp,
                                        color = if (isBrakePressedUI) Color(0xFFFF5252) else Color.Gray,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = "[ S ]",
                                        fontSize = 14.sp,
                                        color = if (isBrakePressedUI) Color(0xFFFF8A80) else Color.DarkGray
                                    )
                                }
                            }

                            // Center Spacer for Steering Wheel
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .weight(1.2f),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(
                                        modifier = Modifier
                                            .size(150.dp)
                                            .graphicsLayer(rotationZ = angleDisplay)
                                    ) {
                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                            val center = this.center
                                            val radius = size.minDimension / 2.0f - 10.dp.toPx()
                                            
                                            // Rim
                                            drawCircle(
                                                color = Color(0xFF1E88E5),
                                                radius = radius,
                                                center = center,
                                                style = Stroke(6.dp.toPx())
                                            )
                                            // Hub
                                            drawCircle(
                                                color = Color.White,
                                                radius = radius * 0.22f,
                                                center = center
                                            )
                                            // Horizontal line
                                            drawLine(
                                                color = Color.White,
                                                start = Offset(center.x - radius, center.y),
                                                end = Offset(center.x + radius, center.y),
                                                strokeWidth = 6.dp.toPx()
                                            )
                                            // Vertical line (downward)
                                            drawLine(
                                                color = Color.White,
                                                start = Offset(center.x, center.y),
                                                end = Offset(center.x, center.y + radius),
                                                strokeWidth = 6.dp.toPx()
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(16.dp))
                                    Text(
                                        text = String.format(Locale.US, "%.1f°", angleDisplay),
                                        fontSize = 20.sp,
                                        color = Color.White
                                    )
                                }
                            }

                            // Right Pedal Area (Gas)
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .weight(1f)
                                    .padding(24.dp)
                                    .background(
                                        color = if (isGasPressedUI) Color(0x3369F0AE) else Color(0x0AFFFFFF),
                                        shape = MaterialTheme.shapes.medium
                                    )
                                    .pointerInput(Unit) {
                                        awaitEachGesture {
                                            awaitFirstDown()
                                            gasPressed = true
                                            isGasPressedUI = true
                                            waitForUpOrCancellation()
                                            gasPressed = false
                                            isGasPressedUI = false
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = "GAS",
                                        fontSize = 24.sp,
                                        color = if (isGasPressedUI) Color(0xFF69F0AE) else Color.Gray,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = "[ W ]",
                                        fontSize = 14.sp,
                                        color = if (isGasPressedUI) Color(0xFFB9F6CA) else Color.DarkGray
                                    )
                                }
                            }
                        }

                        // Top Controls Overlay
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "🟢 Connected",
                                color = Color(0xFF69F0AE),
                                fontSize = 14.sp
                            )

                            // Blackout toggle
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Blackout Screen",
                                    color = Color.Gray,
                                    fontSize = 12.sp
                                )
                                Switch(
                                    checked = isBlackoutMode,
                                    onCheckedChange = { isBlackoutMode = it }
                                )
                            }

                            Button(
                                onClick = { disconnect() },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFFFF5252)
                                )
                            ) {
                                Text("Disconnect", color = Color.White)
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        rotationVectorSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_FASTEST)
        }
        accelerometerSensor?.let {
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
            lastRotationVectorTime = System.currentTimeMillis()
            useAccelerometer = false
            processRotationVector(event)
        } else if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
            // Switch to accelerometer if no rotation vector event has been received in the last 1 second
            if (System.currentTimeMillis() - lastRotationVectorTime > 1000) {
                useAccelerometer = true
            }
            if (useAccelerometer) {
                processAccelerometer(event)
            }
        }
    }

    private fun processRotationVector(event: SensorEvent) {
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

        // Swing-twist decomposition around Z-axis
        val magnitude = Math.sqrt((rW * rW + rZ * rZ).toDouble()).toFloat()
        if (magnitude >= 0.001f) {
            val tw = rW / magnitude
            val tz = rZ / magnitude
            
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
            checkHapticFeedback()
        }
    }

    private fun processAccelerometer(event: SensorEvent) {
        val ax = event.values[0]
        val ay = event.values[1]
        
        // Compute angle: atan2(ax, ay)
        val angleRad = Math.atan2(ax.toDouble(), ay.toDouble())
        var angleDeg = Math.toDegrees(angleRad).toFloat()
        
        if (!isCalibrated) {
            accelCalibAngle = angleDeg
            isCalibrated = true
            cumulativeAngle = 0f
            lastSentAngle = 0f
            return
        }
        
        // Relative angle
        var relativeAngle = angleDeg - accelCalibAngle
        // Normalize to -180 to 180
        if (relativeAngle > 180f) relativeAngle -= 360f
        if (relativeAngle < -180f) relativeAngle += 360f
        
        cumulativeAngle = relativeAngle
        angleDisplayState.floatValue = cumulativeAngle
        checkHapticFeedback()
    }

    private fun checkHapticFeedback() {
        val absAngle = Math.abs(cumulativeAngle)
        if (absAngle >= 90.0f) {
            if (!hasVibratedAtBoundary) {
                triggerVibration()
                hasVibratedAtBoundary = true
            }
        } else if (absAngle < 85.0f) {
            hasVibratedAtBoundary = false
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
