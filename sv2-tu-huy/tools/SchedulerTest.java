import vn.nhom06.sd.tuhuy.client.Countdown;
import vn.nhom06.sd.tuhuy.client.TempStore;
import vn.nhom06.sd.tuhuy.server.DelayQueueScheduler;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Kiem thu phan hen gio va tep tam, khong can Server. java -cp "dist/*" sv2-tu-huy/tools/SchedulerTest.java */
public class SchedulerTest {
    static int passed = 0;

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("FAILED: " + what);
        passed++;
    }

    public static void main(String[] args) throws Exception {
        List<String> order = new CopyOnWriteArrayList<>();
        CountDownLatch done = new CountDownLatch(3);
        long start = System.nanoTime();
        try (DelayQueueScheduler s = new DelayQueueScheduler(id -> { order.add(id); done.countDown(); })) {
            s.schedule("c", 900);
            s.schedule("a", 300);
            s.schedule("b", 600);
            check(done.await(3, TimeUnit.SECONDS), "all tasks ran");
        }
        long ms = (System.nanoTime() - start) / 1_000_000;
        check(order.equals(List.of("a", "b", "c")), "ran in deadline order: " + order);
        check(ms >= 880 && ms < 1500, "ran on time: " + ms);

        // Viec loi duoc thu lai
        CountDownLatch retried = new CountDownLatch(2);
        try (DelayQueueScheduler s = new DelayQueueScheduler(id -> {
            retried.countDown();
            if (retried.getCount() == 1) throw new IllegalStateException("database down (expected)");
        })) {
            s.schedule("x", 0);
            check(retried.await(8, TimeUnit.SECONDS), "failed task retried");
        }

        CountDownLatch expired = new CountDownLatch(1);
        try (Countdown c = new Countdown(new Countdown.Listener() {
            public void tick(String id, long left) { }
            public void expired(String id) { expired.countDown(); }
        })) {
            c.start("m", 1);
            check(!expired.await(700, TimeUnit.MILLISECONDS), "not early");
            check(expired.await(2, TimeUnit.SECONDS), "countdown expired");
        }

        check(TempStore.safeName("../../etc/passwd").equals("passwd"), "no path traversal");
        check(TempStore.safeName("C:\\Windows\\a?.txt").equals("a_.txt"), "windows path");
        check(TempStore.safeName("..").equals("tep"), "dots only");
        check(TempStore.safeName("NUL.txt").equals("_NUL.txt"), "reserved name");
        try (TempStore temp = new TempStore()) {
            String id = UUID.randomUUID().toString();
            Path f = temp.fileFor(id, "báo cáo.txt");
            Files.writeString(f, "x");
            try (TempStore second = new TempStore()) {
                check(Files.exists(f), "another running client keeps its files");
            }
            temp.delete(id);
            check(!Files.exists(f), "temp file deleted");
        }
        System.out.println("PASSED " + passed + " checks");
    }
}
