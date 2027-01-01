# Giao thức SD phiên bản 1 (TCP)

## Khung gói tin (số nguyên big-endian)

| Trường | Byte | Ghi chú |
| --- | --- | --- |
| magic | 2 | `0x5344` |
| version | 1 | `1` |
| type | 1 | mã loại gói |
| requestId | 4 | Client tự tăng; gói Server tự đẩy dùng `0` |
| length | 4 | độ dài phần sau, tối đa 131072 |
| fieldCount | 2 | tối đa 32 |
| fields | n | cặp khóa, giá trị theo `DataOutputStream.writeUTF` |
| body | còn lại | dữ liệu nhị phân |

Khi bật TLS, khung không đổi, chỉ được bọc trong TLS.

## Client gửi

| Loại (mã) | Trường / body | Trả lời |
| --- | --- | --- |
| REGISTER (1) | username, password, displayName, publicKey, privateKey (đã mã hóa) | OK: userId |
| LOGIN (2) | username, password | OK: userId, displayName, publicKey, privateKey |
| LOGOUT (3) | | OK |
| PING (4) | gửi mỗi 30 giây; im lặng 90 giây bị ngắt | OK |
| UPDATE_PROFILE (5) | displayName; khi đổi mật khẩu thêm oldPassword, newPassword, privateKey | OK: displayName |
| USER_LIST (10) | | OK; body mỗi dòng `id TAB username TAB displayName TAB true/false` |
| GET_PUBLIC_KEY (12) | userId | OK: publicKey |
| SEND_MESSAGE (20) | to, ttl (5 đến 86400 giây); body = phong bì mã hóa, tối đa 64KB | OK: messageId |
| OPEN_MESSAGE (22) | messageId | MESSAGE_CONTENT: messageId, from, kind, ttl còn lại; body |
| FILE_OFFER (30) | to, ttl, size (bản mã); body = phong bì chứa tên và khóa | OK: uploadId |
| FILE_CHUNK (31) | uploadId, offset; body = một khối, tối đa 32KB + 16 | OK: received |
| FILE_END (32) | uploadId, sha256 (bản mã) | OK: messageId |
| FILE_DOWNLOAD (33) | messageId, offset | OK; body = khối tiếp theo |
| FILE_CANCEL (34) | uploadId | OK; hủy lượt tải lên dở |
| NOTICE_ACK (35) | type, messageId | OK; xác nhận đã nhận thông báo |

`password` là chuỗi Client dẫn xuất từ mật khẩu bằng PBKDF2, không phải mật khẩu thật.

Yêu cầu lỗi trả về ERROR (101): `code`, `message`. Các mã: BAD_REQUEST, UNAUTHENTICATED,
ALREADY_LOGGED_IN, USERNAME_TAKEN, BAD_CREDENTIALS, NOT_FOUND, TOO_LARGE, BUSY, CORRUPT,
SERVER_ERROR.

## Server tự đẩy

| Loại (mã) | Trường | Khi nào |
| --- | --- | --- |
| USER_STATUS (11) | userId, username, displayName, online | vào, ra hoặc đổi tên |
| NEW_MESSAGE (21) | messageId, from, ttl, kind; tệp thêm size, sha256 | có tin mới, hoặc tin chưa mở khi đăng nhập |
| SEEN (24) | messageId | người nhận đã mở (gửi cho người gửi) |
| EXPIRED (25) | messageId | đã hủy (gửi cho cả hai) |
| HISTORY (27) | messageId, from, to, ttl, kind, mine; tệp thêm size, sha256 | lịch sử tin còn trên Server |

## Quy tắc cho Client

- Đếm ngược theo `ttl` Server gửi; về 0 thì tự xóa dù chưa nhận EXPIRED.
- Nhận EXPIRED thì xóa nội dung khỏi giao diện, bộ nhớ và tệp tạm.
- NEW_MESSAGE có thể lặp lại lúc vừa đăng nhập: lọc trùng theo messageId.
- Gói đẩy có thể xen giữa yêu cầu và trả lời: đọc ở một luồng riêng, ghép bằng requestId.
