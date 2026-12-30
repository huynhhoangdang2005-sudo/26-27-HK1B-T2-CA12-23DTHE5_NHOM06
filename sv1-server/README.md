# Sinh viên 1: Server, giao thức, CSDL

## Tệp chính (trong `src/main/java/vn/nhom06/sd`)

| Tệp | Việc làm |
| --- | --- |
| `protocol/` | Định dạng gói tin, kết nối TCP/TLS. Cả ba phần dùng chung |
| `server/ServerMain`, `ChatServer` | Khởi động, nhận kết nối, giới hạn 200 Client |
| `server/ClientSession` | Mỗi Client một luồng đọc và một luồng ghi có hàng đợi |
| `server/OnlineRegistry` | Danh sách online (ConcurrentHashMap), báo trạng thái |
| `server/service/AuthService` | Đăng ký, đăng nhập, sửa hồ sơ; SHA-256 kèm salt |
| `server/service/MessageService` | Chuyển tin, xem một lần, báo đã xem/đã hủy |
| `server/db/` | Truy vấn MySQL (PreparedStatement) |
| `server/ext/` | Điểm nối để SV2 gắn hẹn giờ và truyền tệp vào Server |

Giao thức: `PROTOCOL.md`. Lược đồ: `sql/schema.sql`. Kiểm thử: `tools/SmokeTest.java`.

## Câu hỏi bảo vệ nên chuẩn bị

- Vì sao mỗi Client có hàng đợi gửi riêng? Một máy mạng chậm không làm nghẽn người khác.
- TCP không giữ ranh giới gói, xử lý thế nào? Mỗi khung có trường độ dài.
- Hai lần mở cùng một tin thì sao? `SELECT ... FOR UPDATE` chỉ cho một lần thành công.
- Server tìm phần của SV2 bằng cách nào? `ServiceLoader`.
