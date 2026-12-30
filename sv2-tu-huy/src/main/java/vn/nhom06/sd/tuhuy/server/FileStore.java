package vn.nhom06.sd.tuhuy.server;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

/** Tệp (đã mã hóa) nằm trên đĩa Server; CSDL chỉ giữ đường dẫn. */
final class FileStore {
    private final Path dir;

    FileStore(Path dir) throws IOException {
        this.dir = Files.createDirectories(dir.toAbsolutePath());
    }

    Path pathFor(String uploadId) {
        return dir.resolve(uploadId + ".sdf");
    }

    /** Xóa tệp mồ côi (tải dở khi Server tắt). Chỉ đụng tới tệp .sdf do Server tạo. */
    void deleteOrphans(Set<String> referenced) throws IOException {
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*.sdf")) {
            for (Path file : files) {
                if (!referenced.contains(file.toString())) Files.delete(file);
            }
        }
    }
}
