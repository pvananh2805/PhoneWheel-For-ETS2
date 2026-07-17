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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.font.FontWeight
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
    private var prevQuaternion = FloatArray(4)
    private var hasPrevQuaternion = false
    private var sensorTypeUsed = 0
    private var lastGyroTimestamp = 0L
    private var sensorModeState = mutableStateOf("Gyroscope")
    private var gyroAxisState = mutableStateOf("Z")
    private var accelAxisState = mutableStateOf("X-Y")

    // Preferences to store IP and Port
    private lateinit var sharedPreferences: SharedPreferences

    // Sensor state
    private var qCalibInvW = 1.0f
    private var qCalibInvX = 0.0f
    private var qCalibInvY = 0.0f
    private var qCalibInvZ = 0.0f
    private var isCalibrated = false

    private var accelCalibAngle = 0.0f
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
        
        sensorModeState.value = sharedPreferences.getString("sensor_mode", "Gyroscope") ?: "Gyroscope"
        gyroAxisState.value = sharedPreferences.getString("gyro_axis", "Z") ?: "Z"
        accelAxisState.value = sharedPreferences.getString("accel_axis", "X-Y") ?: "X-Y"

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        rotationVectorSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        sensorTypeUsed = Sensor.TYPE_GAME_ROTATION_VECTOR
        
        if (rotationVectorSensor == null) {
            rotationVectorSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            sensorTypeUsed = Sensor.TYPE_ROTATION_VECTOR
        }
        
        if (rotationVectorSensor == null) {
            rotationVectorSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
            sensorTypeUsed = Sensor.TYPE_GYROSCOPE
        }

        accelerometerSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        if (rotationVectorSensor == null) {
            sensorModeState.value = "Accelerometer"
            sharedPreferences.edit().putString("sensor_mode", "Accelerometer").apply()
            
            android.widget.Toast.makeText(
                this,
                "Không hỗ trợ con quay hồi chuyển. Đã tự động chuyển sang cảm biến Gia tốc!",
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
            
            var sensorMode by remember { sensorModeState }
            var gyroAxis by remember { gyroAxisState }
            var accelAxis by remember { accelAxisState }

            // Back button handling: Disconnects if currently connected
            BackHandler(enabled = isConnected) {
                disconnect()
            }

            if (!isConnected) {
                // Settings & Calibration Screen
                // Split Layout for Landscape Screens to prevent vertical clipping
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF19191A))
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Left Column: Configuration Settings
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "PhoneWheel Config",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(bottom = 4.dp)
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
                            modifier = Modifier.fillMaxWidth()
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
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text(
                            text = String.format(Locale.US, "Current Angle: %.1f°", angleDisplay),
                            fontSize = 14.sp,
                            color = Color.LightGray
                        )
                    }

                    // Right Column: Sensor Settings & Control Buttons
                    Column(
                        modifier = Modifier
                            .weight(1.2f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = Color(0x0EFFFFFF)
                            )
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = "Sensor Settings",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    modifier = Modifier.padding(bottom = 8.dp)
                                )
                                
                                // Sensor Mode selection
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Sensor Type", fontSize = 12.sp, color = Color.LightGray)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        listOf("Gyroscope", "Accelerometer").forEach { mode ->
                                            val isSelected = sensorMode == mode
                                            Button(
                                                onClick = {
                                                    sensorMode = mode
                                                    sharedPreferences.edit().putString("sensor_mode", mode).apply()
                                                    calibrate()
                                                },
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = if (isSelected) MaterialTheme.colorScheme.primary else Color(0x1AFFFFFF)
                                                ),
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                modifier = Modifier.height(28.dp)
                                            ) {
                                                Text(mode, fontSize = 10.sp, color = if (isSelected) Color.White else Color.LightGray)
                                            }
                                        }
                                    }
                                }
                                
                                Spacer(modifier = Modifier.height(8.dp))
                                
                                // Axis selection depending on type
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Steering Axis", fontSize = 12.sp, color = Color.LightGray)
                                    if (sensorMode == "Gyroscope") {
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            listOf("X", "Y", "Z").forEach { axis ->
                                                val isSelected = gyroAxis == axis
                                                Button(
                                                    onClick = {
                                                        gyroAxis = axis
                                                        sharedPreferences.edit().putString("gyro_axis", axis).apply()
                                                        calibrate()
                                                    },
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = if (isSelected) MaterialTheme.colorScheme.primary else Color(0x1AFFFFFF)
                                                    ),
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                    modifier = Modifier.height(28.dp)
                                                ) {
                                                    Text(axis, fontSize = 10.sp, color = if (isSelected) Color.White else Color.LightGray)
                                                }
                                            }
                                        }
                                    } else {
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            val options = mapOf("X-Y" to "Landscape", "Y-X" to "Portrait")
                                            options.forEach { (axis, label) ->
                                                val isSelected = accelAxis == axis
                                                Button(
                                                    onClick = {
                                                        accelAxis = axis
                                                        sharedPreferences.edit().putString("accel_axis", axis).apply()
                                                        calibrate()
                                                    },
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = if (isSelected) MaterialTheme.colorScheme.primary else Color(0x1AFFFFFF)
                                                    ),
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                    modifier = Modifier.height(28.dp)
                                                ) {
                                                    Text(label, fontSize = 10.sp, color = if (isSelected) Color.White else Color.LightGray)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Bottom Actions Row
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
                                Text("Start Driving")
                            }
                        }
                    }
                }
            } else {
                var isGasPressedUI by remember { mutableStateOf(false) }
                var isBrakePressedUI by remember { mutableStateOf(false) }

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
                                    awaitPointerEventScope {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val pressed = event.changes.any { it.pressed }
                                            brakePressed = pressed
                                            isBrakePressedUI = pressed
                                        }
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
                                    awaitPointerEventScope {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val pressed = event.changes.any { it.pressed }
                                            gasPressed = pressed
                                            isGasPressedUI = pressed
                                        }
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
                            text = "🟢 Driving",
                            color = Color(0xFF69F0AE),
                            fontSize = 14.sp
                        )

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = { calibrate() },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary
                                )
                            ) {
                                Text("Calibrate", color = Color.White)
                            }

                            Button(
                                onClick = { disconnect() },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFFFF5252)
                                )
                            ) {
                                Text("Stop Driving", color = Color.White)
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
        hasPrevQuaternion = false
        lastGyroTimestamp = 0L
    }

    private fun connect() {
        connectionState.value = true
        // Start UDP Sending thread
        udpJob = activityScope.launch(Dispatchers.IO) {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket()
                val address = InetAddress.getByName(targetIp)
                
                // 100Hz Loop (approx 10ms delay)
                while (isActive && connectionState.value) {
                    val startTime = System.currentTimeMillis()
                    
                    val current = cumulativeAngle

                    // UDP JSON payload
                    val payload = String.format(
                        Locale.US,
                        "{\"steer\":%.4f,\"gas\":%b,\"brake\":%b}",
                        current,
                        gasPressed,
                        brakePressed
                    )
                    
                    val bytes = payload.toByteArray()
                    val packet = DatagramPacket(bytes, bytes.size, address, targetPort)
                    socket.send(packet)

                    val elapsed = System.currentTimeMillis() - startTime
                    val sleepTime = 10 - elapsed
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
        if (sensorModeState.value == "Gyroscope") {
            if (event.sensor.type == sensorTypeUsed) {
                if (sensorTypeUsed == Sensor.TYPE_GYROSCOPE) {
                    processRawGyroscope(event)
                } else {
                    processRotationVector(event)
                }
            }
        } else if (sensorModeState.value == "Accelerometer") {
            if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
                processAccelerometer(event)
            }
        }
    }

    private fun processRotationVector(event: SensorEvent) {
        val q_curr = event.values.clone()
        
        // Reconstruct w component if necessary
        val w_curr = if (q_curr.size >= 4) q_curr[3] else {
            val sumSq = q_curr[0] * q_curr[0] + q_curr[1] * q_curr[1] + q_curr[2] * q_curr[2]
            if (sumSq >= 1.0f) 0.0f else Math.sqrt(1.0 - sumSq).toFloat()
        }
        val x_curr = q_curr[0]
        val y_curr = q_curr[1]
        val z_curr = q_curr[2]

        if (!isCalibrated || !hasPrevQuaternion) {
            prevQuaternion[0] = x_curr
            prevQuaternion[1] = y_curr
            prevQuaternion[2] = z_curr
            prevQuaternion[3] = w_curr
            hasPrevQuaternion = true
            isCalibrated = true
            cumulativeAngle = 0f
            lastSentAngle = 0f
            angleDisplayState.floatValue = 0f
            return
        }

        val x_prev = prevQuaternion[0]
        val y_prev = prevQuaternion[1]
        val z_prev = prevQuaternion[2]
        val w_prev = prevQuaternion[3]

        // Relative rotation: q_rel = q_prev* * q_curr
        val w_rel = w_prev * w_curr + x_prev * x_curr + y_prev * y_curr + z_prev * z_curr
        val x_rel = w_prev * x_curr - x_prev * w_curr - y_prev * z_curr + z_prev * y_curr
        val y_rel = w_prev * y_curr + x_prev * z_curr - y_prev * w_curr - z_prev * x_curr
        val z_rel = w_prev * z_curr - x_prev * y_curr + y_prev * x_curr - z_prev * w_curr

        // Local rotation angle (twist) around selected axis of the delta step
        val tw = w_rel
        val tz = when (gyroAxisState.value) {
            "X" -> x_rel
            "Y" -> y_rel
            else -> z_rel // Z-axis (default)
        }
        
        val angleRad = 2.0 * Math.atan2(tz.toDouble(), tw.toDouble())
        var deltaDeg = Math.toDegrees(angleRad).toFloat()

        // Normalize delta to [-180, 180]
        if (deltaDeg > 180f) {
            deltaDeg -= 360f
        } else if (deltaDeg < -180f) {
            deltaDeg += 360f
        }

        updateAngle(deltaDeg)

        // Save current as previous
        prevQuaternion[0] = x_curr
        prevQuaternion[1] = y_curr
        prevQuaternion[2] = z_curr
        prevQuaternion[3] = w_curr
    }

    private fun processRawGyroscope(event: SensorEvent) {
        if (lastGyroTimestamp == 0L) {
            lastGyroTimestamp = event.timestamp
            isCalibrated = true
            cumulativeAngle = 0f
            lastSentAngle = 0f
            angleDisplayState.floatValue = 0f
            return
        }

        val dt = (event.timestamp - lastGyroTimestamp) * 1.0e-9f
        lastGyroTimestamp = event.timestamp

        // Select axis rate based on user choice
        val rate = when (gyroAxisState.value) {
            "X" -> event.values[0]
            "Y" -> event.values[1]
            else -> event.values[2] // Z-axis (default)
        }
        
        val deltaDeg = Math.toDegrees((rate * dt).toDouble()).toFloat()

        if (!isCalibrated) {
            isCalibrated = true
            cumulativeAngle = 0f
            lastSentAngle = 0f
            angleDisplayState.floatValue = 0f
            return
        }

        updateAngle(deltaDeg)
    }

    private fun processAccelerometer(event: SensorEvent) {
        val ax = event.values[0]
        val ay = event.values[1]
        
        val angleRad = if (accelAxisState.value == "Y-X") {
            Math.atan2(ay.toDouble(), ax.toDouble())
        } else {
            Math.atan2(ax.toDouble(), ay.toDouble())
        }
        var angleDeg = Math.toDegrees(angleRad).toFloat()

        if (!isCalibrated) {
            accelCalibAngle = angleDeg
            isCalibrated = true
            cumulativeAngle = 0f
            lastSentAngle = 0f
            angleDisplayState.floatValue = 0f
            return
        }

        var relativeAngle = angleDeg - accelCalibAngle
        if (relativeAngle > 180f) relativeAngle -= 360f
        if (relativeAngle < -180f) relativeAngle += 360f

        val newAngle = relativeAngle
        if (newAngle >= 900f) {
            cumulativeAngle = 900f
        } else if (newAngle <= -900f) {
            cumulativeAngle = -900f
        } else {
            cumulativeAngle = newAngle
        }

        angleDisplayState.floatValue = cumulativeAngle
    }

    private fun updateAngle(deltaDeg: Float) {
        val newAngle = cumulativeAngle + deltaDeg
        if (newAngle >= 900f) {
            if (cumulativeAngle < 900f) {
                triggerVibration()
            }
            cumulativeAngle = 900f
        } else if (newAngle <= -900f) {
            if (cumulativeAngle > -900f) {
                triggerVibration()
            }
            cumulativeAngle = -900f
        } else {
            cumulativeAngle = newAngle
        }

        angleDisplayState.floatValue = cumulativeAngle
    }

    private fun triggerVibration() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(30, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(30)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // Not used
    }
}
