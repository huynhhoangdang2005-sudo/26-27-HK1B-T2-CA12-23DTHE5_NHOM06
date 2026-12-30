CREATE DATABASE IF NOT EXISTS sd_app CHARACTER SET utf8mb4;
USE sd_app;

CREATE TABLE IF NOT EXISTS users (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    username        VARCHAR(32) NOT NULL UNIQUE,
    password_hash   BINARY(32)  NOT NULL,      -- SHA-256(salt + mat khau Client gui len)
    salt            BINARY(16)  NOT NULL,
    display_name    VARCHAR(64) NOT NULL,
    public_key      VARCHAR(600)  NOT NULL,    -- khoa cong khai RSA (Base64)
    private_key_enc VARCHAR(2400) NOT NULL,    -- khoa rieng DA MA HOA o Client
    created_at_ms   BIGINT      NOT NULL
);

-- Moc thoi gian luu bang mili giay (epoch) de tranh lech mui gio.
CREATE TABLE IF NOT EXISTS messages (
    id            CHAR(36) PRIMARY KEY,
    sender_id     BIGINT NOT NULL,
    recipient_id  BIGINT NOT NULL,
    kind          ENUM('TEXT','FILE') NOT NULL,
    content       MEDIUMBLOB NOT NULL,      -- phong bi AES/RSA (server khong doc duoc)
    file_path     VARCHAR(500) NULL,        -- FILE: tep da ma hoa tren dia Server
    file_size     BIGINT NULL,
    sha256        CHAR(64) NULL,            -- ma bam cua tep da ma hoa
    ttl_seconds   INT NOT NULL,
    created_at_ms BIGINT NOT NULL,
    opened_at_ms  BIGINT NULL,
    expires_at_ms BIGINT NULL,              -- chi co sau khi nguoi nhan mo
    INDEX idx_pending (recipient_id, opened_at_ms),
    FOREIGN KEY (sender_id) REFERENCES users(id),
    FOREIGN KEY (recipient_id) REFERENCES users(id)
);

-- Thong bao SEEN/EXPIRED cho nguoi dang offline (chi luu ma, khong luu noi dung).
CREATE TABLE IF NOT EXISTS notices (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id    BIGINT NOT NULL,
    type       VARCHAR(10) NOT NULL,
    message_id CHAR(36) NOT NULL,
    INDEX idx_user (user_id),
    FOREIGN KEY (user_id) REFERENCES users(id)
);

-- Nhat ky huy: chi thoi diem va ma noi dung.
CREATE TABLE IF NOT EXISTS destroy_log (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    message_id      CHAR(36) NOT NULL,
    destroyed_at_ms BIGINT NOT NULL
);
