# Sinh viên 3: giao diện Swing, mã hóa, kiểm thử

## Tệp chính (trong `src/main/java/vn/nhom06/sd/client`)

| Tệp | Việc làm |
| --- | --- |
| `ui/LoginFrame` | Đăng nhập, đăng ký, chọn Server và TLS |
| `ui/MainFrame` | Danh sách người dùng, tìm kiếm, trò chuyện, gửi tệp, thông báo |
| `ui/MessageCard` | Một tin: nút Xem, đếm ngược, xóa nội dung |
| `ui/ProfileDialog` | Đổi tên hiển thị, đổi mật khẩu |
| `app/ChatClient` | Nghiệp vụ, không phụ thuộc Swing |
| `net/ClientConnection` | Luồng đọc riêng, ghép yêu cầu với trả lời, PING 30 giây |
| `crypto/Crypto` | AES-256-GCM, RSA-2048 OAEP, PBKDF2 |

Kiểm thử cả hệ thống: `java -cp "dist/*" sv3-swing/tools/EndToEndTest.java`

## Mã hóa hoạt động thế nào

1. Từ mật khẩu, PBKDF2 tạo hai khóa: một gửi cho Server để đăng nhập, một chỉ ở Client.
2. Đăng ký: tạo cặp khóa RSA; khóa riêng được mã hóa bằng khóa thứ hai rồi mới gửi lên.
3. Gửi tin: mã hóa bằng khóa AES ngẫu nhiên, khóa AES mã hóa bằng khóa công khai người nhận.
4. Tệp: mỗi khối mã hóa AES-GCM, khóa tệp nằm trong phong bì gửi người nhận.

## Câu hỏi bảo vệ nên chuẩn bị

- Vì sao không gọi mạng trên luồng Swing? Giao diện sẽ bị treo.
- Server có đọc được tin không? Server chỉ lưu bản mã (xem giới hạn ở README gốc).
