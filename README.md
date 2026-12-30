# Nhóm 06: Gửi/nhận tệp và tin nhắn tự hủy

Java 17 trở lên, Maven, MySQL 8.

## Mỗi sinh viên quản lý một thư mục

| Thư mục | Người phụ trách | Nội dung |
| --- | --- | --- |
| `sv1-server` | Sinh viên 1 | Giao thức, Server đa luồng, đăng ký/đăng nhập, CSDL MySQL |
| `sv2-tu-huy` | Sinh viên 2 | Hẹn giờ tự hủy, truyền tệp theo khối, xóa tệp hết hạn |
| `sv3-swing` | Sinh viên 3 | Giao diện Swing, mã hóa AES/RSA, kiểm thử cả hệ thống |

Phụ thuộc một chiều: `sv3-swing` dùng `sv2-tu-huy`, `sv2-tu-huy` dùng `sv1-server`.
Đổi giao thức hoặc interface thì báo cho hai người còn lại.

## Chạy lần đầu

1. Tạo bảng: `mysql -u root -p -e "source sv1-server/sql/schema.sql"`
   (nếu đã chạy lược đồ bản cũ, chạy `DROP DATABASE sd_app;` trước; dữ liệu cũ sẽ mất).
2. Trong `mysql -u root -p`, thay `mat_khau_cua_ban`:

       CREATE USER 'sd'@'localhost' IDENTIFIED BY 'mat_khau_cua_ban';
       GRANT ALL ON sd_app.* TO 'sd'@'localhost';

3. Đóng gói (đứng ở thư mục gốc, cần mạng ở lần đầu): `mvn package`
4. Chạy Server (lệnh cho cmd):

       set SD_DB_PASSWORD=mat_khau_cua_ban
       java -cp "dist/*" vn.nhom06.sd.server.ServerMain

   Dòng đầu trong PowerShell là `$env:SD_DB_PASSWORD="mat_khau_cua_ban"`,
   trong Linux/macOS là `export SD_DB_PASSWORD=mat_khau_cua_ban`.

5. Mở Client (mỗi người một cửa sổ): `java -cp "dist/*" vn.nhom06.sd.client.ui.ClientMain`

Nhập địa chỉ Server, tên đăng nhập, mật khẩu rồi bấm **Đăng ký** (lần đầu) hoặc **Đăng nhập**.

Biến môi trường của Server: `SD_PORT` (5555), `SD_DB_USER` (sd), `SD_DB_URL`,
`SD_FILE_DIR` (server-files), `SD_MAX_FILE_MB` (100), `SD_KEYSTORE`, `SD_KEYSTORE_PASSWORD`.

## Kiểm thử (Server đang chạy)

    java -cp "dist/*" sv1-server/tools/SmokeTest.java
    java -cp "dist/*" sv2-tu-huy/tools/SchedulerTest.java
    java -cp "dist/*" sv3-swing/tools/EndToEndTest.java

Nếu dùng JDK 17, thêm `-Dfile.encoding=UTF-8` sau chữ `java`.

## Mỗi thiết bị ở một mạng khác nhau

Mọi dữ liệu đi qua Server, nên chỉ cần Client nào cũng kết nối tới được Server.
Cho phép cổng TCP 5555 trên tường lửa của máy Server.

**Cách 1, Tailscale (nên dùng):** cài trên máy Server và các máy Client
(https://tailscale.com/download), đưa vào cùng một tailnet, chạy `tailscale ip -4`
trên máy Server rồi nhập địa chỉ đó vào ô "Địa chỉ Server".

**Cách 2, IP công khai hoặc VPS, bắt buộc bật TLS** (thay IP_SERVER):

    keytool -genkeypair -alias sd -keyalg RSA -keysize 2048 -validity 365 -dname CN=sd-server -ext "SAN=ip:IP_SERVER" -keystore server.p12 -storetype PKCS12
    keytool -exportcert -alias sd -keystore server.p12 -rfc -file server.crt

Server: đặt `SD_KEYSTORE=server.p12` và `SD_KEYSTORE_PASSWORD`.
Mỗi Client: chép **chỉ** `server.crt`, rồi:

    keytool -importcert -noprompt -alias sd -file server.crt -keystore client-trust.p12 -storetype PKCS12 -storepass changeit
    java "-Djavax.net.ssl.trustStore=client-trust.p12" "-Djavax.net.ssl.trustStorePassword=changeit" -cp "dist/*" vn.nhom06.sd.client.ui.ClientMain

và đánh dấu ô "Kết nối TLS". Chỉ mở cổng 5555, không mở cổng 3306 của MySQL.

## Giới hạn cần nêu trong báo cáo

- Không ngăn được chụp màn hình hoặc sao chép nội dung trước khi tự hủy.
- Server phát khóa công khai: một Server bị chiếm quyền có thể đánh tráo khóa để đọc tin mới.
  Người gửi cũng chưa được xác thực bằng chữ ký.
- Server biết ai gửi cho ai, lúc nào, kích thước bao nhiêu; chỉ nội dung và tên tệp được mã hóa.
- Quên mật khẩu thì không đọc được tin đang chờ.
- Đồng hồ tự hủy chỉ chạy khi người nhận mở; tin chưa mở được giữ vô thời hạn.
- Java không cho xóa chắc chắn chuỗi trong bộ nhớ.
- Mất kết nối thì Client quay về màn hình đăng nhập, chưa tự kết nối lại.
- Chưa giới hạn số lần đăng ký hay số kết nối theo IP.
