package vn.nhom06.sd.tuhuy.server;

import vn.nhom06.sd.server.ext.ServerExtension;
import vn.nhom06.sd.server.ext.UserFiles;
import vn.nhom06.sd.server.service.ExpiryScheduler;
import vn.nhom06.sd.server.service.MessageService;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;

/**
 * Gắn phần của SV2 vào Server (khai báo trong META-INF/services).
 * Biến môi trường: SD_FILE_DIR (mặc định server-files), SD_MAX_FILE_MB (mặc định 100).
 */
public final class FileServerExtension implements ServerExtension {
    private MessageService messages;
    private FileStore store;
    private long maxBytes;

    @Override
    public ExpiryScheduler scheduler(ExpiryScheduler.Action action) {
        return new DelayQueueScheduler(action);
    }

    @Override
    public void init(MessageService messages) throws IOException, SQLException {
        this.messages = messages;
        String dir = System.getenv().getOrDefault("SD_FILE_DIR", "server-files");
        this.maxBytes = Long.parseLong(System.getenv().getOrDefault("SD_MAX_FILE_MB", "100")) * 1024 * 1024;
        this.store = new FileStore(Path.of(dir));
        store.deleteOrphans(messages.storedFilePaths());
    }

    @Override
    public UserFiles openFor(long userId) {
        return new FileSession(userId, messages, store, maxBytes);
    }
}
