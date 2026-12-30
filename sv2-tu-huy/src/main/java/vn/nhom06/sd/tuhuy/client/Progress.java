package vn.nhom06.sd.tuhuy.client;

/** Báo tiến trình truyền tệp. */
public interface Progress {
    void update(long doneBytes, long totalBytes);
}
