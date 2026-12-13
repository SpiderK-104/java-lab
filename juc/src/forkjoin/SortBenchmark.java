package forkjoin;

import java.util.Arrays;
import java.util.concurrent.*;

public class SortBenchmark {

    private static final int SIZE = 10_000_000;
    private static final int THRESHOLD = 100_000;
    private static final int CPU_CORES = Runtime.getRuntime().availableProcessors();

    public static void main(String[] args) throws Exception {
        System.out.println("========================================");
        System.out.println("  排序性能对比");
        System.out.println("  数组长度: " + SIZE);
        System.out.println("  CPU 核心数: " + CPU_CORES);
        System.out.println("========================================\n");

        // === JVM 预热 ===
        System.out.println(">>> JVM 预热中...");
        for (int i = 0; i < 3; i++) {
            int[] warm = generateRandomArray(1_000_000);
            Arrays.sort(warm);
            Arrays.parallelSort(warm);
        }
        System.out.println(">>> 预热完成\n");

        int[] arr1 = generateRandomArray(SIZE);
        int[] arr2 = Arrays.copyOf(arr1, arr1.length);
        int[] arr3 = Arrays.copyOf(arr1, arr1.length);
        int[] arr4 = Arrays.copyOf(arr1, arr1.length);

        // 1. 串行排序
        long t1 = bench("串行 Arrays.sort", () -> Arrays.sort(arr1));
        verifySorted(arr1, "串行 Arrays.sort");

        // 2. ForkJoinPool + ParallelSort
        long t2 = bench("ForkJoinPool 并行排序", () -> {
            ForkJoinPool pool = new ForkJoinPool();
            pool.invoke(new ParallelSort(arr2, 0, arr2.length));
            pool.shutdown();
        });
        verifySorted(arr2, "ForkJoinPool 并行排序");

        // 3. 普通线程池 + Future 分治
        long t3 = bench("普通线程池 分治排序", () -> threadPoolSort(arr3));
        verifySorted(arr3, "普通线程池 分治排序");

        // 4. JDK 内置 Arrays.parallelSort
        long t4 = bench("Arrays.parallelSort", () -> Arrays.parallelSort(arr4));
        verifySorted(arr4, "Arrays.parallelSort");

        // 汇总
        System.out.println("\n========================================");
        System.out.println("  耗时汇总 (毫秒)");
        System.out.println("========================================");
        System.out.printf("  %-22s : %8d ms%n", "串行 Arrays.sort", t1);
        System.out.printf("  %-22s : %8d ms  (快 %.1fx)%n", "ForkJoinPool 并行排序", t2, (double) t1 / t2);
        System.out.printf("  %-22s : %8d ms  (快 %.1fx)%n", "普通线程池 分治排序", t3, (double) t1 / t3);
        System.out.printf("  %-22s : %8d ms  (快 %.1fx)%n", "Arrays.parallelSort", t4, (double) t1 / t4);
        System.out.println("========================================");
    }

    private static int[] generateRandomArray(int size) {
        int[] arr = new int[size];
        for (int i = 0; i < size; i++) {
            arr[i] = ThreadLocalRandom.current().nextInt();
        }
        return arr;
    }

    private static long bench(String name, Runnable task) {
        long start = System.nanoTime();
        task.run();
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        System.out.printf("[%s] 耗时: %d ms%n", name, elapsed);
        return elapsed;
    }

    private static void threadPoolSort(int[] array) {
        ExecutorService pool = Executors.newFixedThreadPool(CPU_CORES);
        try {
            sortRecursive(array, 0, array.length, pool);
        } catch (Exception e) {
            e.printStackTrace();
        } finally {
            pool.shutdown();
        }
    }

    private static void sortRecursive(int[] array, int start, int end, ExecutorService pool) throws Exception {
        if (end - start <= THRESHOLD) {
            Arrays.sort(array, start, end);
            return;
        }
        int mid = start + (end - start) / 2;

        Future<?> leftFuture = pool.submit(() -> {
            try { sortRecursive(array, start, mid, pool); } catch (Exception e) { throw new RuntimeException(e); }
        });
        Future<?> rightFuture = pool.submit(() -> {
            try { sortRecursive(array, mid, end, pool); } catch (Exception e) { throw new RuntimeException(e); }
        });

        leftFuture.get();
        rightFuture.get();
        merge(array, start, mid, end);
    }

    private static void merge(int[] array, int start, int mid, int end) {
        int[] temp = new int[end - start];
        int i = start, j = mid, k = 0;
        while (i < mid && j < end) {
            temp[k++] = array[i] <= array[j] ? array[i++] : array[j++];
        }
        while (i < mid) temp[k++] = array[i++];
        while (j < end) temp[k++] = array[j++];
        System.arraycopy(temp, 0, array, start, temp.length);
    }

    private static void verifySorted(int[] arr, String name) {
        for (int i = 1; i < arr.length; i++) {
            if (arr[i] < arr[i - 1]) {
                System.out.println("[ERROR] " + name + " 排序不正确! 在 index=" + i);
                return;
            }
        }
        System.out.println("[OK] " + name + " 排序正确");
    }
}