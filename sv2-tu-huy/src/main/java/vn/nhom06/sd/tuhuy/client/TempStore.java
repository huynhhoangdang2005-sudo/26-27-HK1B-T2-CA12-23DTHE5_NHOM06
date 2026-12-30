package vn.nhom06.sd.tuhuy.client;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Tệp tạm của một phiên Client, xóa khi tin hết hạn.
 * Mỗi phiên giữ khóa trên thư mục của mình; thư mục không còn ai khóa
 * (Client trước bị tắt đột ngột) được dọn ở lần chạy sau.
 */
public final class TempStore implements AutoCloseable {
    private static final String PREFIX = "nhom06-sd-";

    private final Path root;
    private final FileChannel lockChannel;
    private final Set<Path> toRetry = ConcurrentHashMap.newKeySet();
    private final ScheduledExecutorService retry = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "temp-cleaner");
        t.setDaemon(true);
        return t;
    });
    private final Thread hook = new Thread(this::deleteAll);

    public TempStore() throws IOException {
        cleanAbandoned();
        root = Files.createTempDirectory(PREFIX);
        lockChannel = FileChannel.open(root.resolve(".lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        lockChannel.lock();
        Runtime.getRuntime().addShutdownHook(hook);
        // Windows không cho xóa tệp đang mở trong ứng dụng khác: thử lại định kỳ.
        retry.scheduleWithFixedDelay(() -> toRetry.removeIf(TempStore::deleteTree), 2, 2, TimeUnit.SECONDS);
    }

    /** Đường dẫn để lưu tệp của một tin; tên tệp từ người gửi được làm sạch. */
    public Path fileFor(String messageId, String fileName) throws IOException {
        Path dir = Files.createDirectories(dirOf(messageId));
        String name = safeName(fileName);
        try {
            return dir.resolve(name);
        } catch (InvalidPathException e) {
            // Máy dùng bảng mã không có chữ tiếng Việt (ví dụ Linux với locale C).
            return dir.resolve(name.replaceAll("[^\\x20-\\x7e]", "_"));
        }
    }

    public void delete(String messageId) {
        Path dir = dirOf(messageId);
        if (!deleteTree(dir)) toRetry.add(dir);
    }

    private Path dirOf(String messageId) {
        return root.resolve(UUID.fromString(messageId).toString());   // chặn đường dẫn lạ
    }

    /** Bỏ phần thư mục và ký tự cấm để tên tệp không thể thoát ra khỏi thư mục tạm. */
    public static String safeName(String name) {
        String base = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        base = base.replaceAll("[\\p{Cntrl}<>:\"|?*]", "_").replaceAll("^\\.+", "").replaceAll("[. ]+$", "");
        if (base.length() > 100) base = base.substring(base.length() - 100);
        if (base.matches("(?i)(con|prn|aux|nul|com\\d|lpt\\d)(\\..*)?")) base = "_" + base;
        return base.isEmpty() ? "tep" : base;
    }

    private static boolean deleteTree(Path dir) {
        if (!Files.exists(dir)) return true;
        try {
            Files.walkFileTree(dir, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes a) throws IOException {
                    Files.delete(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path d, IOException e) throws IOException {
                    Files.delete(d);
                    return FileVisitResult.CONTINUE;
                }
            });
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static void cleanAbandoned() {
        Path tmp = Path.of(System.getProperty("java.io.tmpdir"));
        try (DirectoryStream<Path> dirs = Files.newDirectoryStream(tmp, PREFIX + "*")) {
            for (Path dir : dirs) {
                Path lockFile = dir.resolve(".lock");
                if (!Files.exists(lockFile)) continue;
                boolean free;
                try (FileChannel channel = FileChannel.open(lockFile, StandardOpenOption.WRITE);
                     FileLock lock = channel.tryLock()) {
                    free = lock != null;
                } catch (IOException | OverlappingFileLockException e) {
                    free = false;
                }
                if (free) deleteTree(dir);
            }
        } catch (IOException e) {
            // Không dọn được thì lần chạy sau thử lại.
        }
    }

    private void deleteAll() {
        try {
            lockChannel.close();
        } catch (IOException e) {
            // vẫn thử xóa thư mục
        }
        deleteTree(root);
    }

    @Override
    public void close() {
        retry.shutdownNow();
        deleteAll();
        try {
            Runtime.getRuntime().removeShutdownHook(hook);
        } catch (IllegalStateException e) {
            // JVM đang tắt
        }
    }
}
