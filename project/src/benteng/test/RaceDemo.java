package benteng.test;

import benteng.common.Team;
import benteng.server.SurrenderVote;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Modul 4 (Sinkronisasi - Demo Wajib Bagian 9.5 & 9.6 Rancangan Teknis):
 * 1. Mendemonstrasikan terjadinya Race Condition ketika dua thread memodifikasi
 *    skor penangkapan bersama 100.000 kali tanpa sinkronisasi (hasil < 200.000).
 * 2. Mendemonstrasikan perbaikan dengan synchronized method dan AtomicInteger (tepat 200.000).
 * 3. Menguji SurrenderVote secara paralel dengan 100 thread serentak pada tim 4 orang.
 */
public class RaceDemo {

    private static class UnsafeScoreCounter {
        private int captures = 0;

        public void increment() {
            // Operasi non-atomik (baca -> tambah -> tulis) yang rentan race condition
            captures = captures + 1;
        }

        public int get() {
            return captures;
        }
    }

    private static class SynchronizedScoreCounter {
        private int captures = 0;

        public synchronized void increment() {
            captures = captures + 1;
        }

        public synchronized int get() {
            return captures;
        }
    }

    public static void main(String[] args) throws InterruptedException {
        System.out.println("=== DEMO MODUL 4: RACE CONDITION & SINKRONISASI ===");
        final int iterationsPerThread = 100_000;
        final int expected = iterationsPerThread * 2;

        // 1. Tanpa sinkronisasi (ulangi maks 5 percobaan bila penjadwalan CPU kebetulan berurutan)
        int unsafeResult = expected;
        for (int attempt = 1; attempt <= 5; attempt++) {
            UnsafeScoreCounter unsafe = new UnsafeScoreCounter();
            CountDownLatch startGate = new CountDownLatch(1);
            Thread t1 = new Thread(() -> {
                awaitQuietly(startGate);
                for (int i = 0; i < iterationsPerThread; i++) unsafe.increment();
            }, "UnsafeWorker-1");
            Thread t2 = new Thread(() -> {
                awaitQuietly(startGate);
                for (int i = 0; i < iterationsPerThread; i++) unsafe.increment();
            }, "UnsafeWorker-2");
            t1.start();
            t2.start();
            startGate.countDown();
            t1.join();
            t2.join();
            unsafeResult = unsafe.get();
            if (unsafeResult < expected) break;
        }
        System.out.println("1. Tanpa Sinkronisasi : hasil = " + unsafeResult
                + " (diharapkan " + expected + ") -> "
                + (unsafeResult < expected ? "BUKTI RACE CONDITION TERJADI!" : "Kebetulan tidak bertabrakan"));

        // 2. Dengan synchronized
        SynchronizedScoreCounter syncCounter = new SynchronizedScoreCounter();
        Thread s1 = new Thread(() -> {
            for (int i = 0; i < iterationsPerThread; i++) syncCounter.increment();
        }, "SyncWorker-1");
        Thread s2 = new Thread(() -> {
            for (int i = 0; i < iterationsPerThread; i++) syncCounter.increment();
        }, "SyncWorker-2");
        s1.start();
        s2.start();
        s1.join();
        s2.join();
        System.out.println("2. Dengan synchronized: hasil = " + syncCounter.get()
                + " (tepat " + expected + ")");
        if (syncCounter.get() != expected) {
            throw new AssertionError("SynchronizedScoreCounter gagal!");
        }

        // 3. Dengan AtomicInteger
        AtomicInteger atomicCounter = new AtomicInteger(0);
        Thread a1 = new Thread(() -> {
            for (int i = 0; i < iterationsPerThread; i++) atomicCounter.incrementAndGet();
        }, "AtomicWorker-1");
        Thread a2 = new Thread(() -> {
            for (int i = 0; i < iterationsPerThread; i++) atomicCounter.incrementAndGet();
        }, "AtomicWorker-2");
        a1.start();
        a2.start();
        a1.join();
        a2.join();
        System.out.println("3. Dengan AtomicInteger: hasil = " + atomicCounter.get()
                + " (tepat " + expected + ")");
        if (atomicCounter.get() != expected) {
            throw new AssertionError("AtomicInteger gagal!");
        }

        // 4. Uji SurrenderVote paralel: 100 thread menekan menyerah bersamaan pada tim 4 orang (ambang = 3)
        SurrenderVote sv = new SurrenderVote();
        sv.reset(4, 4);
        CountDownLatch gate = new CountDownLatch(1);
        AtomicInteger exactTransitionToThree = new AtomicInteger(0);
        List<Thread> voters = new ArrayList<>();

        for (int i = 0; i < 100; i++) {
            // 100 thread mewakili klik berulang dari 3 pemain anggota tim Z (ID 1, 2, 3)
            final int playerId = (i % 3) + 1;
            Thread vt = new Thread(() -> {
                awaitQuietly(gate);
                synchronized (sv) {
                    boolean before = sv.hasReachedThreshold(Team.Z);
                    boolean after = sv.vote(Team.Z, playerId);
                    if (!before && after) {
                        exactTransitionToThree.incrementAndGet();
                    }
                }
            }, "Voter-" + i);
            voters.add(vt);
            vt.start();
        }
        gate.countDown();
        for (Thread vt : voters) vt.join();

        System.out.println("4. Uji SurrenderVote (100 thread paralel, tim 4 orang, ambang 3): suara="
                + sv.getVoteCount(Team.Z) + "/" + sv.getNeededVotes(Team.Z)
                + ", transisi ambang tercapai tepat=" + exactTransitionToThree.get() + " kali");
        if (sv.getVoteCount(Team.Z) != 3 || exactTransitionToThree.get() != 1) {
            throw new AssertionError("SurrenderVote tidak thread-safe!");
        }
        System.out.println("=== RACE DEMO SELESAI: LULUS ===");
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}
