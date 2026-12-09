package benteng.test;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.concurrent.CountDownLatch;

/**
 * Modul 4 (Sinkronisasi - Demo Wajib Bagian 9.4 & 9.5 Rancangan Teknis):
 * 1. Mendemonstrasikan terjadinya DEADLOCK ketika dua thread mengunci lobbyLock dan registryLock
 *    dengan urutan terbalik (dideteksi otomatis dengan batas waktu sehingga tidak membekukan tes).
 * 2. Mendemonstrasikan perbaikan dengan aturan urutan penguncian konsisten:
 *      1) lobbyLock  ->  2) registryLock  ->  3) inputLock
 */
public class DeadlockDemo {

    public static void main(String[] args) throws InterruptedException {
        System.out.println("=== DEMO MODUL 4: DEADLOCK & URUTAN PENGUNCIAN KONSISTEN ===");

        // ---------------------------------------------------------------------
        // BAGIAN 1: VERSI SALAH (Urutan kunci terbalik -> Deadlock!)
        // ---------------------------------------------------------------------
        final Object badLobbyLock = new Object();
        final Object badRegistryLock = new Object();
        CountDownLatch bothAcquiredFirst = new CountDownLatch(2);

        Thread bad1 = new Thread(() -> {
            synchronized (badLobbyLock) {
                bothAcquiredFirst.countDown();
                sleepQuietly(80);
                synchronized (badRegistryLock) {
                    System.out.println("Baris ini tidak akan tercetak saat deadlock.");
                }
            }
        }, "BadLockOrder-A");
        bad1.setDaemon(true); // Daemon agar JVM tetap bisa keluar bersih setelah deteksi deadlock

        Thread bad2 = new Thread(() -> {
            synchronized (badRegistryLock) { // Urutan terbalik!
                bothAcquiredFirst.countDown();
                sleepQuietly(80);
                synchronized (badLobbyLock) {
                    System.out.println("Baris ini tidak akan tercetak saat deadlock.");
                }
            }
        }, "BadLockOrder-B");
        bad2.setDaemon(true);

        bad1.start();
        bad2.start();
        bothAcquiredFirst.await();
        bad1.join(350);
        bad2.join(50);

        ThreadMXBean mxBean = ManagementFactory.getThreadMXBean();
        long[] deadlockedIds = mxBean.findDeadlockedThreads();
        boolean stuck = bad1.isAlive() && bad2.isAlive();
        System.out.println("1. Versi Urutan Kunci Terbalik : thread membeku=" + stuck
                + ", terdeteksi ThreadMXBean=" + (deadlockedIds != null && deadlockedIds.length >= 2)
                + " -> BUKTI DEADLOCK!");
        if (!stuck) {
            throw new AssertionError("Deadlock seharusnya terjadi pada urutan kunci terbalik!");
        }

        // ---------------------------------------------------------------------
        // BAGIAN 2: VERSI PERBAIKAN (Urutan tetap: 1) lobbyLock -> 2) registryLock -> 3) inputLock)
        // ---------------------------------------------------------------------
        final Object lobbyLock = new Object();
        final Object registryLock = new Object();
        final Object inputLock = new Object();
        final int[] sharedWork = {0};

        Runnable safeTask = () -> {
            for (int i = 0; i < 10_000; i++) {
                synchronized (lobbyLock) {
                    synchronized (registryLock) {
                        synchronized (inputLock) {
                            sharedWork[0]++;
                        }
                    }
                }
            }
        };

        Thread good1 = new Thread(safeTask, "ConsistentOrder-A");
        Thread good2 = new Thread(safeTask, "ConsistentOrder-B");
        long t0 = System.currentTimeMillis();
        good1.start();
        good2.start();
        good1.join(3000);
        good2.join(3000);
        long elapsed = System.currentTimeMillis() - t0;

        if (good1.isAlive() || good2.isAlive() || sharedWork[0] != 20_000) {
            throw new AssertionError("Versi urutan kunci konsisten gagal selesai!");
        }
        System.out.println("2. Versi Urutan Kunci Konsisten (lobby -> registry -> input): selesai lancar "
                + sharedWork[0] + " operasi dalam " + elapsed + " ms tanpa deadlock.");
        System.out.println("=== DEADLOCK DEMO SELESAI: LULUS ===");
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}
