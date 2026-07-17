# PhoneWheel - Vô lăng Android cho Euro Truck Simulator 2 (ETS2)

Ứng dụng biến điện thoại Android của bạn thành một vô lăng ảo chất lượng cao để chơi Euro Truck Simulator 2 hoặc American Truck Simulator trên Windows PC với độ trễ tối thiểu (<20ms), hỗ trợ xoay vô hạn vòng và rung phản hồi.

---

## 🚀 Tính năng nổi bật
* **Độ trễ cực thấp (<20ms):** Sử dụng kết nối mạng không trạng thái UDP truyền tải ở tần số 120Hz.
* **Xoay vô hạn vòng (Infinite Rotation):** Sử dụng thuật toán Swing-Twist Decomposition giúp lọc nhiễu góc nghiêng điện thoại và hỗ trợ xoay vô lăng nhiều vòng như vô lăng thật, không bị giới hạn góc hay gimbal lock.
* **Giao diện tối giản (Blackout Screen):** Sau khi kết nối thành công, màn hình điện thoại tự động chuyển sang màu đen để tránh chói mắt khi chơi game trong bóng tối.
* **Phím Ga & Phanh ẩn:** Nửa trái màn hình đen là phím Phanh (S), nửa phải là phím Ga (W). Hỗ trợ cảm ứng đa điểm (multi-touch) giữ để chạy liên tục.
* **Rung phản hồi (Haptic Limits):** Điện thoại rung nhẹ một lần khi xoay gần tới giới hạn của cổ tay (90 độ) để báo hiệu trả lái.
* **Bộ thu Windows mượt mà:** Receiver trên Windows viết bằng Python và PySide6, tích hợp bộ tích lũy sub-pixel để chuột di chuyển cực kỳ mượt mà, giả lập bàn phím/chuột qua lớp DirectInput của hệ điều hành nên tương thích 100% với game.

---

## 📂 Cấu trúc thư mục
```
PhoneWheel/
│
├── android/          # Dự án Android Studio (Kotlin + Jetpack Compose)
│
├── receiver/         # Dự án Python Windows Receiver (PySide6)
│   └── main.py
│
├── protocol/         # Đặc tả giao thức mạng truyền thông UDP
│   └── protocol.md
│
└── README.md         # Hướng dẫn sử dụng chính
```

---

## 💻 Hướng dẫn chạy Windows Receiver

### 1. Cài đặt Python và Thư viện
Đảm bảo máy tính của bạn đã cài đặt Python 3.8+.
Chạy lệnh sau trong Command Prompt để cài đặt thư viện giao diện PySide6:
```bash
pip install PySide6
```

### 2. Chạy ứng dụng Receiver
Di chuyển vào thư mục `receiver` và chạy tệp:
```bash
python receiver/main.py
```
*Giao diện sẽ hiển thị địa chỉ **Server IP** và **Port** hiện tại của máy tính để bạn nhập vào điện thoại.*

---

## 📱 Hướng dẫn build và cài đặt Android App (APK)

Ứng dụng Android có thể biên dịch ra file APK cài đặt trực tiếp.

### Build file APK từ Command Line:
Chạy lệnh Gradle trong thư mục `android/`:
```bash
cd android
./gradlew assembleRelease
```
*Tệp APK sau khi build thành công sẽ nằm ở đường dẫn: `android/app/build/outputs/apk/release/app-release-unsigned.apk` hoặc `app-release.apk`.*

---

## ⚙️ Cấu hình thiết lập trong game ETS2 / ATS

Để game nhận tín hiệu vô lăng điện thoại một cách hoàn hảo nhất:
1. Vào game **ETS2 -> Settings -> Controls**.
2. Tại dòng trên cùng chọn: **Keyboard + Mouse (Steer with mouse)**.
3. Gán phím lái:
   * **Acceleration (Ga):** Phím **W**
   * **Brake/Reverse (Phanh/Lùi):** Phím **S**
4. Kéo thanh cuộn xuống dưới cùng và **giảm tối đa (về 0)** các thông số sau:
   * **Mouse Steering Sensitivity (Độ nhạy chuột lái)** -> Kéo về 0 (hoặc rất thấp để tránh giật).
   * **Steering Deadzone (Vùng chết vô lăng)** -> Kéo về 0.
5. Khi bắt đầu chơi:
   * Đặt điện thoại nằm ngang thăng bằng trên tay.
   * Bấm **Calibrate** trên điện thoại để nhận diện góc 0 độ làm tâm vô lăng.
   * Bấm **Connect** để màn hình chuyển sang đen và bắt đầu lái.
   * Để ngắt kết nối hoặc quay lại cấu hình: Bấm nút **Back (Trở lại)** trên Android hoặc chạm đúp hai lần vào vùng **giữa trên cùng** của màn hình điện thoại.
