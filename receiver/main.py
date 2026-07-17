import sys
import socket
import json
import threading
import time
import ctypes
from ctypes import wintypes
from PySide6.QtCore import Qt, QTimer, Signal, Slot, QObject
from PySide6.QtWidgets import (
    QApplication, QMainWindow, QWidget, QVBoxLayout, QHBoxLayout,
    QLabel, QSlider, QGroupBox, QPushButton, QProgressBar
)

# ==========================================
# Windows API DirectInput keyboard & mouse emulation
# ==========================================
SendInput = ctypes.windll.user32.SendInput

class KeyBdInput(ctypes.Structure):
    _fields_ = [
        ("wVk", wintypes.WORD),
        ("wScan", wintypes.WORD),
        ("dwFlags", wintypes.DWORD),
        ("time", wintypes.DWORD),
        ("dwExtraInfo", ctypes.c_void_p)
    ]

class HardwareInput(ctypes.Structure):
    _fields_ = [
        ("uMsg", wintypes.DWORD),
        ("wParamL", wintypes.WORD),
        ("wParamH", wintypes.WORD)
    ]

class MouseInput(ctypes.Structure):
    _fields_ = [
        ("dx", wintypes.LONG),
        ("dy", wintypes.LONG),
        ("mouseData", wintypes.DWORD),
        ("dwFlags", wintypes.DWORD),
        ("time", wintypes.DWORD),
        ("dwExtraInfo", ctypes.c_void_p)
    ]

class Input_I(ctypes.Union):
    _fields_ = [
        ("ki", KeyBdInput),
        ("mi", MouseInput),
        ("hi", HardwareInput)
    ]

class Input(ctypes.Structure):
    _fields_ = [
        ("type", wintypes.DWORD),
        ("ii", Input_I)
    ]

INPUT_KEYBOARD = 1
KEYEVENTF_SCANCODE = 0x0008
KEYEVENTF_KEYUP = 0x0002

# DirectInput Scan codes for W (Gas) and S (Brake)
SCAN_W = 0x11
SCAN_S = 0x1F

def press_key(scancode):
    extra = ctypes.c_void_p(0)
    ii_ = Input_I()
    ii_.ki = KeyBdInput(0, scancode, KEYEVENTF_SCANCODE, 0, ctypes.pointer(extra))
    x = Input(ctypes.c_ulong(INPUT_KEYBOARD), ii_)
    SendInput(1, ctypes.pointer(x), ctypes.sizeof(x))

def release_key(scancode):
    extra = ctypes.c_void_p(0)
    ii_ = Input_I()
    ii_.ki = KeyBdInput(0, scancode, KEYEVENTF_SCANCODE | KEYEVENTF_KEYUP, 0, ctypes.pointer(extra))
    x = Input(ctypes.c_ulong(INPUT_KEYBOARD), ii_)
    SendInput(1, ctypes.pointer(x), ctypes.sizeof(x))

def move_mouse(dx, dy):
    # relative move
    ctypes.windll.user32.mouse_event(0x0001, int(dx), int(dy), 0, 0)


# ==========================================
# Signal handler to bridge threads and PySide UI
# ==========================================
class TelemetryReceiver(QObject):
    data_received = Signal(float, bool, bool)  # cumulative_angle, gas, brake
    packet_stats = Signal(int, float)  # packets_per_sec, latency_ms

    def __init__(self, port=5005):
        super().__init__()
        self.port = port
        self.running = False
        self.socket = None
        self.thread = None

        # Thread variables
        self.packet_count = 0
        self.last_stats_time = time.time()
        
        # Simulated controls state
        self.gas_state = False
        self.brake_state = False
        
        # Accumulators
        self.cumulative_angle = 0.0
        
        # Get screen dimensions for absolute mouse mapping
        app = QApplication.instance()
        if app:
            screen = app.primaryScreen()
            if screen:
                geom = screen.geometry()
                self.screen_width = geom.width()
                self.screen_height = geom.height()
            else:
                self.screen_width = 1920
                self.screen_height = 1080
        else:
            self.screen_width = 1920
            self.screen_height = 1080
        
        # Configurable parameters (thread-safe reads)
        self.sensitivity = 15.0
        self.deadzone = 0.1

    def start(self):
        self.running = True
        self.socket = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        self.socket.bind(("0.0.0.0", self.port))
        self.socket.settimeout(0.5)
        
        self.thread = threading.Thread(target=self._recv_loop, daemon=True)
        self.thread.start()

    def stop(self):
        self.running = False
        if self.socket:
            self.socket.close()
        if self.thread:
            self.thread.join(timeout=1.0)
            
        # Release keys upon disconnect
        if self.gas_state:
            release_key(SCAN_W)
        if self.brake_state:
            release_key(SCAN_S)

    def update_config(self, sensitivity, deadzone):
        self.sensitivity = sensitivity
        self.deadzone = deadzone

    def _recv_loop(self):
        while self.running:
            try:
                data, addr = self.socket.recvfrom(1024)
                now = time.time()
                
                # Statistics calculation
                self.packet_count += 1
                if now - self.last_stats_time >= 1.0:
                    pps = self.packet_count
                    self.packet_count = 0
                    self.last_stats_time = now
                    # We compute average ping dummy stat, or calculate based on timestamps
                    self.packet_stats.emit(pps, 1.5)

                # Parse packet
                payload = json.loads(data.decode("utf-8"))
                steer = payload.get("steer", 0.0)
                gas = payload.get("gas", False)
                brake = payload.get("brake", False)

                # Track cumulative steering for visualizer
                self.cumulative_angle = steer

                # Process steering using absolute mouse mapping
                # Apply deadzone
                if abs(steer) < self.deadzone:
                    steer_val = 0.0
                else:
                    steer_val = steer

                # Apply sensitivity scaling (15 is default, meaning 1.0x)
                scaled_steer = steer_val * (self.sensitivity / 15.0)

                # Map -900 to 900 to 0 to screen_width
                mouseX = int((scaled_steer + 900.0) * self.screen_width / 1800.0)
                if mouseX < 0:
                    mouseX = 0
                if mouseX > self.screen_width:
                    mouseX = self.screen_width

                # Set cursor position on Windows screen
                ctypes.windll.user32.SetCursorPos(mouseX, int(self.screen_height / 2))

                # Process keyboard inputs
                if gas != self.gas_state:
                    if gas:
                        press_key(SCAN_W)
                    else:
                        release_key(SCAN_W)
                    self.gas_state = gas

                if brake != self.brake_state:
                    if brake:
                        press_key(SCAN_S)
                    else:
                        release_key(SCAN_S)
                    self.brake_state = brake

                self.data_received.emit(self.cumulative_angle, gas, brake)

            except socket.timeout:
                # No packet received
                pass
            except Exception as e:
                # Print errors or socket closed on exit
                if self.running:
                    print(f"UDP Error: {e}")


# ==========================================
# MainWindow class
# ==========================================
class MainWindow(QMainWindow):
    def __init__(self):
        super().__init__()
        self.setWindowTitle("PhoneWheel Receiver for ETS2")
        self.setMinimumSize(450, 480)
        
        self.receiver = TelemetryReceiver()
        self.last_packet_time = 0.0
        
        self.setup_ui()
        self.apply_dark_theme()
        
        # Status check timer
        self.status_timer = QTimer()
        self.status_timer.timeout.connect(self.check_connection_timeout)
        self.status_timer.start(500)

        # Wire socket signals
        self.receiver.data_received.connect(self.on_data_received)
        self.receiver.packet_stats.connect(self.on_stats_received)
        
        # Start listening
        self.receiver.start()

    def setup_ui(self):
        central_widget = QWidget(self)
        self.setCentralWidget(central_widget)
        layout = QVBoxLayout(central_widget)
        layout.setSpacing(16)
        layout.setContentsMargins(20, 20, 20, 20)

        # IP Address display
        local_ips = self.get_local_ips()
        ip_list_str = ", ".join(local_ips) if local_ips else "No connection"
        self.lbl_ip = QLabel(f"<b>Server IP:</b> {ip_list_str} | <b>Port:</b> 5005")
        self.lbl_ip.setAlignment(Qt.AlignCenter)
        layout.addWidget(self.lbl_ip)

        # Status group
        grp_status = QGroupBox("Trạng thái kết nối")
        status_layout = QVBoxLayout(grp_status)
        
        self.lbl_status = QLabel("<font color='#f44336'>🔴 Đang ngắt kết nối</font>")
        self.lbl_status.setAlignment(Qt.AlignCenter)
        self.lbl_status.setStyleSheet("font-size: 16px; font-weight: bold;")
        status_layout.addWidget(self.lbl_status)
        
        self.lbl_stats = QLabel("Tốc độ gói tin: 0 pps | Độ trễ: -- ms")
        self.lbl_stats.setAlignment(Qt.AlignCenter)
        status_layout.addWidget(self.lbl_stats)
        
        layout.addWidget(grp_status)

        # Visual Steering Meter
        grp_meter = QGroupBox("Góc xoay vô lăng hiện tại")
        meter_layout = QVBoxLayout(grp_meter)
        
        self.lbl_angle = QLabel("0.0°")
        self.lbl_angle.setAlignment(Qt.AlignCenter)
        self.lbl_angle.setStyleSheet("font-size: 24px; font-weight: bold; color: #1e88e5;")
        meter_layout.addWidget(self.lbl_angle)

        self.progress_bar = QProgressBar()
        self.progress_bar.setRange(-180, 180)
        self.progress_bar.setValue(0)
        self.progress_bar.setTextVisible(False)
        self.progress_bar.setFixedHeight(12)
        meter_layout.addWidget(self.progress_bar)
        
        # Gas & Brake Visual Status Indicators
        hbox_pedals = QHBoxLayout()
        self.lbl_gas = QLabel("Ga (W): OFF")
        self.lbl_gas.setStyleSheet("font-weight: bold; color: #555555;")
        self.lbl_gas.setAlignment(Qt.AlignCenter)
        
        self.lbl_brake = QLabel("Phanh (S): OFF")
        self.lbl_brake.setStyleSheet("font-weight: bold; color: #555555;")
        self.lbl_brake.setAlignment(Qt.AlignCenter)
        
        hbox_pedals.addWidget(self.lbl_brake)
        hbox_pedals.addWidget(self.lbl_gas)
        meter_layout.addLayout(hbox_pedals)

        layout.addWidget(grp_meter)

        # Config sliders
        grp_config = QGroupBox("Cấu hình nhạy & Deadzone")
        config_layout = QVBoxLayout(grp_config)
        
        # Sensitivity Slider
        config_layout.addWidget(QLabel("Độ nhạy vô lăng (Steering Sensitivity):"))
        hbox_sens = QHBoxLayout()
        self.sld_sens = QSlider(Qt.Horizontal)
        self.sld_sens.setRange(1, 50)
        self.sld_sens.setValue(15)
        self.lbl_sens_val = QLabel("15")
        hbox_sens.addWidget(self.sld_sens)
        hbox_sens.addWidget(self.lbl_sens_val)
        config_layout.addLayout(hbox_sens)
        
        # Deadzone Slider
        config_layout.addWidget(QLabel("Vùng chết vô lăng (Deadzone - độ):"))
        hbox_dead = QHBoxLayout()
        self.sld_dead = QSlider(Qt.Horizontal)
        self.sld_dead.setRange(0, 20)  # representing 0.0 to 2.0 degrees
        self.sld_dead.setValue(1)      # default 0.1
        self.lbl_dead_val = QLabel("0.1°")
        hbox_dead.addWidget(self.sld_dead)
        hbox_dead.addWidget(self.lbl_dead_val)
        config_layout.addLayout(hbox_dead)
        
        layout.addWidget(grp_config)

        # Help instructions
        grp_help = QGroupBox("Hướng dẫn cài đặt trong ETS2")
        help_layout = QVBoxLayout(grp_help)
        help_txt = (
            "1. Chọn chế độ điều khiển: <b>Bàn phím + Chuột (Steer with mouse)</b>.<br>"
            "2. Gán ga (Gas) thành phím <b>W</b> và Phanh/Lùi (Brake) thành phím <b>S</b>.<br>"
            "3. Giảm tối đa độ nhạy chuột và vùng chết trong game về 0.<br>"
            "4. Nhấn Calibrate trên điện thoại khi để ngang để đặt tâm vô lăng."
        )
        lbl_help = QLabel(help_txt)
        lbl_help.setWordWrap(True)
        lbl_help.setStyleSheet("font-size: 11px; line-height: 14px;")
        help_layout.addWidget(lbl_help)
        layout.addWidget(grp_help)

        # Connections
        self.sld_sens.valueChanged.connect(self.on_config_changed)
        self.sld_dead.valueChanged.connect(self.on_config_changed)
        
        # Apply initial settings
        self.on_config_changed()

    def get_local_ips(self):
        ips = []
        try:
            # Get IP addresses
            hostname = socket.gethostname()
            for ip in socket.gethostbyname_ex(hostname)[2]:
                if not ip.startswith("127."):
                    ips.append(ip)
        except Exception:
            pass
        return ips

    def apply_dark_theme(self):
        self.setStyleSheet("""
            QMainWindow {
                background-color: #121212;
            }
            QLabel {
                color: #e0e0e0;
                font-size: 12px;
            }
            QGroupBox {
                border: 1px solid #2d2d2d;
                border-radius: 8px;
                margin-top: 14px;
                font-weight: bold;
                color: #ffffff;
                padding-top: 16px;
            }
            QGroupBox::title {
                subcontrol-origin: margin;
                subcontrol-position: top left;
                left: 10px;
                padding: 0 5px;
            }
            QSlider::groove:horizontal {
                border: 1px solid #2d2d2d;
                height: 6px;
                background: #1e1e1e;
                border-radius: 3px;
            }
            QSlider::handle:horizontal {
                background: #1e88e5;
                width: 14px;
                margin: -4px 0;
                border-radius: 7px;
            }
            QProgressBar {
                background-color: #1e1e1e;
                border: 1px solid #2d2d2d;
                border-radius: 6px;
            }
            QProgressBar::chunk {
                background-color: #1e88e5;
                border-radius: 5px;
            }
        """)

    @Slot()
    def on_config_changed(self):
        sens = self.sld_sens.value()
        dead = self.sld_dead.value() / 10.0
        
        self.lbl_sens_val.setText(str(sens))
        self.lbl_dead_val.setText(f"{dead:.1f}°")
        
        self.receiver.update_config(float(sens), dead)

    @Slot(float, bool, bool)
    def on_data_received(self, angle, gas, brake):
        self.last_packet_time = time.time()
        self.lbl_status.setText("<font color='#4caf50'>🟢 Đang kết nối</font>")
        
        self.lbl_angle.setText(f"{angle:.1f}°")
        # Visual display progress bar, clip angle to -180 to 180
        val = int(angle)
        if val < -180: val = -180
        if val > 180: val = 180
        self.progress_bar.setValue(val)
        
        if gas:
            self.lbl_gas.setText("Ga (W): ACTIVE")
            self.lbl_gas.setStyleSheet("font-weight: bold; color: #4caf50;")
        else:
            self.lbl_gas.setText("Ga (W): OFF")
            self.lbl_gas.setStyleSheet("font-weight: bold; color: #555555;")
            
        if brake:
            self.lbl_brake.setText("Phanh (S): ACTIVE")
            self.lbl_brake.setStyleSheet("font-weight: bold; color: #f44336;")
        else:
            self.lbl_brake.setText("Phanh (S): OFF")
            self.lbl_brake.setStyleSheet("font-weight: bold; color: #555555;")

    @Slot(int, float)
    def on_stats_received(self, pps, latency):
        self.lbl_stats.setText(f"Tốc độ gói tin: {pps} pps | Độ trễ: ~{latency:.1f} ms")

    def check_connection_timeout(self):
        if time.time() - self.last_packet_time > 1.0:
            # Timeout
            self.lbl_status.setText("<font color='#f44336'>🔴 Đang ngắt kết nối</font>")
            self.lbl_stats.setText("Tốc độ gói tin: 0 pps | Độ trễ: -- ms")
            self.progress_bar.setValue(0)
            self.lbl_angle.setText("0.0°")
            self.lbl_gas.setText("Ga (W): OFF")
            self.lbl_gas.setStyleSheet("font-weight: bold; color: #555555;")
            self.lbl_brake.setText("Phanh (S): OFF")
            self.lbl_brake.setStyleSheet("font-weight: bold; color: #555555;")

    def closeEvent(self, event):
        self.receiver.stop()
        event.accept()

if __name__ == "__main__":
    app = QApplication(sys.argv)
    window = MainWindow()
    window.show()
    sys.exit(app.exec())
