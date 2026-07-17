# PhoneWheel Change Log (Nhật ký thay đổi)

## [v1.0.0] - 2026-07-17

Đây là phiên bản phát hành đầu tiên (Initial Release) của dự án **PhoneWheel**.

### Các tính năng đã hoàn thành:

#### 1. Ứng dụng Android (Kotlin & Jetpack Compose):
* **Cảm biến và Tính toán góc:**
  * Tích hợp cảm biến vector quay (`Rotation Vector`) độ chính xác cao.
  * Sử dụng thuật toán phân tách **Swing-Twist Decomposition** để trích xuất góc xoay xung quanh pháp tuyến màn hình (trục Z), loại bỏ hoàn toàn ảnh hưởng khi điện thoại bị nghiêng trước/sau.
  * Hỗ trợ **xoay vô hạn vòng** (Unwrap angle) cho vô lăng ảo để có thể xoay nhiều vòng liên tục giống vô lăng thật mà không bị giới hạn góc hay nhảy vị trí.
* **Giao diện & Tương tác:**
  * Chế độ **Blackout screen** (màn hình đen hoàn toàn) sau khi kết nối giúp chống chói mắt khi chơi game đêm.
  * Thiết lập phím cảm ứng ẩn: Nửa trái màn hình là **Brake (Phanh - S)**, nửa phải là **Gas (Ga - W)** với tính năng đa điểm (multi-touch).
  * Hỗ trợ cử chỉ chạm đúp (Double Tap) ở góc trên để ngắt kết nối nhanh chóng hoặc dùng phím Back.
* **Rung phản hồi (Haptic):**
  * Tự động rung nhẹ 1 lần khi xoay gần tới giới hạn của cổ tay (90 độ) để báo hiệu trả lái cho người dùng.
* **Mạng và Truyền dữ liệu:**
  * Luồng gửi gói tin UDP nền đạt tần số **120Hz** ổn định, đảm bảo độ trễ truyền dữ liệu mạng dưới 2ms.
  * Lưu trữ cấu hình IP và Port đã nhập bằng `SharedPreferences` để không cần nhập lại ở lần mở sau.

#### 2. Windows Receiver (Python & PySide6):
* **Giao diện người dùng (GUI):**
  * Thiết kế giao diện tối (Dark Mode) hiện đại, trực quan bằng PySide6.
  * Thanh tiến trình visual đo góc xoay vô lăng hiện tại theo thời gian thực từ -180° đến 180°.
  * Bộ hiển thị trạng thái ga/phanh đổi màu tự động (Xanh/Đỏ/Xám).
  * Hiển thị trực tiếp các thông số kỹ thuật: Tốc độ gói tin (pps) và Độ trễ (ping).
* **Mô phỏng thiết bị ngoại vi:**
  * Giả lập di chuyển chuột tương đối thông qua API Windows `mouse_event` (ctypes) độ trễ 0ms.
  * Áp dụng thuật toán **Tích lũy sub-pixel** để gom các bước di chuyển chuột dạng số thập phân, đảm bảo độ mượt tối đa trong game.
  * Mô phỏng phím bấm W/S bằng API `SendInput` tương thích hoàn toàn với lớp DirectInput của các game 3D (tránh bị game chặn phím giả lập thông thường).
  * Tích hợp thanh trượt cấu hình độ nhạy lái (Sensitivity) và vùng chết (Deadzone) cập nhật trực tiếp.

#### 3. Tài liệu đặc tả:
* Hoàn thiện đặc tả cấu trúc gói tin UDP JSON trong `protocol/protocol.md`.
* Hướng dẫn thiết lập chi tiết cách gán phím, giảm độ nhạy trong game ETS2 tại `README.md`.
