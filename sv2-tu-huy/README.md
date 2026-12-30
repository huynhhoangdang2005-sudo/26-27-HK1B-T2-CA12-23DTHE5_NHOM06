# Sinh viên 2: tự hủy và truyền tệp

## Tệp chính (trong `src/main/java/vn/nhom06/sd/tuhuy`)

| Tệp | Việc làm |
| --- | --- |
| `server/DelayQueueScheduler` | Hủy đúng thời điểm, không quét CSDL mỗi giây |
| `server/FileSession` | Nhận và trả tệp theo khối 32KB, kiểm tra SHA-256 |
| `server/FileStore` | Lưu tệp đã mã hóa trên đĩa, dọn tệp mồ côi |
| `server/FileServerExtension` | Gắn vào Server của SV1 (khai báo trong `META-INF/services`) |
| `client/FileTransferClient` | Gửi, tải, giải mã tệp và báo tiến trình |
| `client/Countdown` | Đếm ngược theo TTL Server gửi |
| `client/TempStore` | Tệp tạm, xóa khi hết hạn hoặc khi Client bị tắt đột ngột |
| `client/Requester`, `ChunkCipher` | Phần SV3 cài đặt: mạng và mã hóa |

Kiểm thử không cần Server: `java -cp "dist/*" sv2-tu-huy/tools/SchedulerTest.java`

## Câu hỏi bảo vệ nên chuẩn bị

- Vì sao dùng DelayQueue? Luồng thợ ngủ tới đúng hạn gần nhất.
- Server khởi động lại thì sao? Lập lịch lại từ `expires_at_ms` trong CSDL.
- Tệp lớn mà TTL ngắn thì sao? Tải bản mã trước, mở tin mới nhận khóa và bắt đầu tính giờ.
- Tên tệp kiểu `../../x` thì sao? `TempStore.safeName` bỏ hết phần thư mục.
