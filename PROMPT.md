# PhoneWheel - Android Steering Wheel for ETS2

## Mục tiêu

Xây dựng một ứng dụng biến điện thoại Android thành vô lăng cho Euro Truck Simulator 2 (ETS2) và American Truck Simulator (ATS).

Ứng dụng ưu tiên:

- Độ trễ thấp (<20ms)
- Mượt
- Ổn định
- Dễ sử dụng
- Cảm giác giống vô lăng thật

Không cần giao diện đẹp.
Ưu tiên trải nghiệm lái.

---

# Kiến trúc

```
Android
    │
Rotation Sensor
    │
UDP (120Hz)
    │
Windows Receiver
    │
Mouse Output
    │
ETS2
```

---

# Android

## Ngôn ngữ

- Kotlin
- Jetpack Compose

## Cảm biến

Sử dụng:

- Rotation Vector
- Gyroscope

Không dùng Camera.

---

# Giao diện

Không cần màn hình hiển thị kiểu gamepad.

Chỉ cần:

- Connect
- Disconnect
- Calibrate

Sau khi kết nối thành công:

**Toàn bộ màn hình chuyển thành màu đen.**

Không hiển thị:

- góc
- số liệu
- debug
- nút

Mục tiêu là để người chơi chỉ cần cầm điện thoại như một vô lăng.

---

# Điều khiển

## Steering

Điện thoại đóng vai trò là vô lăng.

Khi người dùng xoay điện thoại:

- Chuột phải tự di chuyển theo hướng xoay.
- Không gửi vị trí tuyệt đối.
- Chỉ gửi delta (độ thay đổi).

Ví dụ:

```
0°
↓

10°
↓

20°
↓

30°
↓

40°
```

PC sẽ liên tục cộng delta để chuột tiếp tục di chuyển.

=> Vô lăng trong ETS2 có thể quay nhiều vòng.

Không giới hạn ±90°.

Không reset sau mỗi vòng.

---

# Infinite Rotation

Ứng dụng phải hỗ trợ xoay liên tục.

Ví dụ:

```
0°

↓

90°

↓

180°

↓

270°

↓

360°

↓

450°

↓

540°
```

Chuột vẫn tiếp tục chạy theo chiều xoay.

Không bị khóa góc.

Không nhảy.

Không reset.

---

# Rung phản hồi

Khi người dùng xoay điện thoại tới giới hạn vật lý của cổ tay (gần hết biên xoay):

Điện thoại rung nhẹ **một lần**.

Mục đích:

- báo hiệu đã gần hết góc xoay
- người dùng biết nên trả lái

Không rung liên tục.

Chỉ rung khi chạm ngưỡng.

---

# Calibration

Có nút:

```
Calibrate
```

Sau khi nhấn:

Góc hiện tại được coi là:

```
0°
```

---

# Smooth

Có:

- Low-pass Filter
- Deadzone
- Adaptive Sensitivity

Ví dụ:

Deadzone:

```
0.5°

↓

Ignore
```

---

# Gas / Brake

Có hai nút:

- Gas
- Brake

Giữ để gửi liên tục.

---

# Giao tiếp

UDP

120Hz

Packet:

```json
{
  "steer": -2.35,
  "gas": true,
  "brake": false
}
```

---

# Windows Receiver

Ngôn ngữ:

Python

Có GUI đơn giản.

Hiển thị:

- Connected
- Ping
- Packet/s
- Current Steering

---

# Mouse Output

Chuột phải di chuyển theo chiều xoay điện thoại.

Ví dụ:

Xoay sang trái:

```
Mouse ←
```

Xoay sang phải:

```
Mouse →
```

Không được:

- giật
- mất bước
- rung

Ưu tiên cảm giác mượt.

---

# Kết nối

Có:

- Auto reconnect
- Heartbeat
- Timeout detection

---

# Build

Project phải build thành công.

Không để TODO.

Không viết demo.

Nếu build lỗi:

- tự sửa
- build lại

Chỉ kết thúc khi project chạy được.

---

# Cấu trúc Project

```
PhoneWheel/
│
├── android/
│
├── receiver/
│
├── protocol/
│
├── docs/
│
└── README.md
```

---

# Mục tiêu cuối cùng

Người dùng chỉ cần:

1. Mở app.
2. Connect.
3. Màn hình chuyển sang màu đen.
4. Cầm điện thoại như vô lăng.
5. Xoay điện thoại.
6. Chuột tự di chuyển theo hướng xoay.
7. ETS2 nhận chuột và vô lăng quay nhiều vòng như vô lăng thật.
8. Khi xoay gần hết biên, điện thoại rung để báo hiệu.