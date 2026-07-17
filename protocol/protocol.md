# Giao thức truyền thông PhoneWheel (UDP JSON)

Ứng dụng PhoneWheel gửi dữ liệu điều khiển từ điện thoại Android tới máy tính Windows qua giao thức mạng UDP không trạng thái để đảm bảo độ trễ tối thiểu (<2ms trên mạng nội bộ).

## 1. Thiết lập mạng
* **Giao thức:** UDP (User Datagram Protocol)
* **Cổng mặc định:** `5005` (có thể tùy chỉnh)
* **Tần số gửi tin:** 120Hz (khoảng 8.3ms một gói tin)

---

## 2. Cấu trúc gói tin (Payload JSON)
Mỗi gói tin được mã hóa dưới dạng chuỗi JSON UTF-8 phẳng với các trường sau:

```json
{
  "steer": -2.35,
  "gas": true,
  "brake": false
}
```

### Chi tiết các trường:
1. **`steer` (Float):**
   * Ý nghĩa: Độ biến thiên góc xoay (steering delta) của điện thoại xung quanh trục vuông góc với màn hình (Local Z-axis) kể từ gói tin gần nhất được gửi đi.
   * Đơn vị: Độ (Degrees).
   * Giá trị:
     * `< 0`: Đang xoay về phía bên trái (ngược chiều kim đồng hồ).
     * `> 0`: Đang xoay về phía bên phải (thuận chiều kim đồng hồ).
     * `= 0`: Không xoay điện thoại hoặc góc xoay nằm trong vùng chết (Deadzone).
   * Nhờ thuật toán Swing-Twist Decomposition, giá trị này loại bỏ hoàn toàn các góc nghiêng trước/sau (pitch) và chỉ tính góc quay vô lăng thuần túy.

2. **`gas` (Boolean):**
   * `true`: Người dùng đang nhấn giữ vùng ga (nửa màn hình bên phải).
   * `false`: Người dùng không chạm vùng ga.

3. **`brake` (Boolean):**
   * `true`: Người dùng đang nhấn giữ vùng phanh (nửa màn hình bên trái).
   * `false`: Người dùng không chạm vùng phanh.

---

## 3. Cách xử lý tại Windows Receiver
* **Steering:**
  * Bộ thu nhận (Receiver) duy trì một bộ tích lũy số thực `mouse_accumulator_x` cho chuyển động chuột.
  * Khi nhận được gói tin, góc xoay chuột sẽ được tính bằng: `dx_float = steer * sensitivity`.
  * Bộ thu nhận cộng `dx_float` vào `mouse_accumulator_x`, lấy phần nguyên để di chuyển chuột (`mouse_event`), và giữ lại phần dư thập phân cho gói tin tiếp theo để đảm bảo chuyển động sub-pixel mượt mà nhất.
* **Gas & Brake:**
  * Giả lập nhấn phím **W** khi `gas` chuyển từ `false -> true` và thả phím **W** khi `gas` chuyển từ `true -> false`.
  * Giả lập nhấn phím **S** khi `brake` chuyển từ `false -> true` và thả phím **S** khi `brake` chuyển từ `true -> false`.
  * Sử dụng Windows `SendInput` API với Scan Code (DirectInput) để vượt qua lớp bảo vệ của game.
