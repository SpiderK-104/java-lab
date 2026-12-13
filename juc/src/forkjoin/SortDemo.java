package forkjoin;

import java.util.Arrays;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public class SortDemo {

    // ===== 演示参数 =====
    private static final int SIZE = 200_0000;          // 200万数据
    private static final int THRESHOLD = 2_0000;       // 叶子任务阈值，保证能拆分
    private static final int CPU_CORES = Runtime.getRuntime().availableProcessors();

    public static void main(String[] args) throws Exception {
        System.out.println("========================================");
        System.out.println("  排序性能对比 (10 万数据)");
        System.out.println("  数组长度   : " + SIZE);
        System.out.println("  CPU 核心数 : " + CPU_CORES);
        System.out.println("  阈值       : " + THRESHOLD);
        System.out.println("========================================\n");

        // ===== JVM 预热 =====
        System.out.println(">>> JVM 预热中...");
        for (int i = 0; i < 5; i++) {
            int[] warm = generateRandomArray(50_000);
            Arrays.sort(warm);
            Arrays.parallelSort(warm);
            ForkJoinPool pool = new ForkJoinPool();
            pool.invoke(new ForkJoinMergeSort(warm, 0, warm.length, THRESHOLD));
            pool.shutdown();
        }
        System.out.println(">>> 预热完成\n");

        // 同一份随机数据复制 4 份，保证公平对比
        int[] base = generateRandomArray(SIZE);
        int[] arr1 = Arrays.copyOf(base, base.length);
        int[] arr2 = Arrays.copyOf(base, base.length);
        int[] arr3 = Arrays.copyOf(base, base.length);
        int[] arr4 = Arrays.copyOf(base, base.length);

        // 1. 串行 Arrays.sort
        long t1 = bench("串行 Arrays.sort", () -> Arrays.sort(arr1));
        verifySorted(arr1, "串行 Arrays.sort");

        // 2. ForkJoinPool 并行归并排序
        long t2 = bench("ForkJoinPool 并行排序", () -> {
            ForkJoinPool pool = new ForkJoinPool();
            try {
                pool.invoke(new ForkJoinMergeSort(arr2, 0, arr2.length, THRESHOLD));
            } finally {
                pool.shutdown();
            }
        });
        verifySorted(arr2, "ForkJoinPool 并行排序");

        // 3. 普通线程池 + Future 分治（修正版，避免嵌套阻塞）
        long t3 = bench("普通线程池 分治排序", () -> {
            try {
                threadPoolSort(arr3);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        verifySorted(arr3, "普通线程池 分治排序");

        // 4. JDK 内置 Arrays.parallelSort
        long t4 = bench("Arrays.parallelSort", () -> Arrays.parallelSort(arr4));
        verifySorted(arr4, "Arrays.parallelSort");

        // ===== 汇总 =====
        System.out.println("\n========================================");
        System.out.println("  耗时汇总 (毫秒)");
        System.out.println("========================================");
        System.out.printf("  %-24s : %6d ms%n", "串行 Arrays.sort", t1);
        printSpeedup("ForkJoinPool 并行排序", t2, t1);
        printSpeedup("普通线程池 分治排序", t3, t1);
        printSpeedup("Arrays.parallelSort", t4, t1);
        System.out.println("========================================");
    }

    // ==========================================================
    //  ForkJoin 并行归并排序任务
    // ==========================================================
    static class ForkJoinMergeSort extends RecursiveAction {
        private final int[] array;
        private final int start, end;
        private final int threshold;

        ForkJoinMergeSort(int[] array, int start, int end, int threshold) {
            this.array = array;
            this.start = start;
            this.end = end;
            this.threshold = threshold;
        }

        @Override
        protected void compute() {
            // 叶子任务：直接排序
            if (end - start <= threshold) {
                Arrays.sort(array, start, end);
                return;
            }
            int mid = start + (end - start) / 2;
            ForkJoinMergeSort left = new ForkJoinMergeSort(array, start, mid, threshold);
            ForkJoinMergeSort right = new ForkJoinMergeSort(array, mid, end, threshold);

            // 左右并行执行（invokeAll 内部会 fork 两个任务，然后 join）
            invokeAll(left, right);

            // 合并两个已排序区间
            merge(array, start, mid, end);
        }

        private static void merge(int[] a, int lo, int mid, int hi) {
            int[] temp = new int[hi - lo];
            int i = lo, j = mid, k = 0;
            while (i < mid && j < hi) {
                temp[k++] = a[i] <= a[j] ? a[i++] : a[j++];
            }
            while (i < mid) temp[k++] = a[i++];
            while (j < hi)  temp[k++] = a[j++];
            System.arraycopy(temp, 0, a, lo, temp.length);
        }
    }

    // ==========================================================
    //  普通线程池版本（修正版）
    //  只在顶层拆一次，左右两半各交给一个线程；
    //  每半内部再用串行 Arrays.sort，避免嵌套 submit + get 导致的线程饥饿。
    //  这样既能体现"并行"，又不会把线程池工作线程全部阻塞。
    // ==========================================================
    private static void threadPoolSort(int[] array) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(CPU_CORES);
        try {
            int mid = array.length / 2;
            Future<?> left  = pool.submit(() -> Arrays.sort(array, 0, mid));
            Future<?> right = pool.submit(() -> Arrays.sort(array, mid, array.length));
            left.get();
            right.get();

            // 合并两半
            merge(array, 0, mid, array.length);
        } finally {
            pool.shutdown();
        }
    }

    /** 更贴近原 demo 的"分治 + 线程池"版本：用 invokeAll 一次性提交左右，避免嵌套阻塞。
     *  如果你想让普通线程池也做完整归并分治，可以用这个方法替换 threadPoolSort。 */
    @SuppressWarnings("unused")
    private static void threadPoolSortRecursive(int[] array) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(CPU_CORES);
        try {
            pool.submit(() -> {
                try {
                    sortRecursive(array, 0, array.length, pool, THRESHOLD);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }).get();
        } finally {
            pool.shutdown();
        }
    }

    private static void sortRecursive(int[] array, int start, int end,
                                      ExecutorService pool, int threshold) throws Exception {
        if (end - start <= threshold) {
            Arrays.sort(array, start, end);
            return;
        }
        int mid = start + (end - start) / 2;

        // 关键：用 invokeAll 提交两个 Callable，一次性等待，而不是 submit 后立刻 get 其中一个
        Future<?> left  = pool.submit(() -> {
            try { sortRecursive(array, start, mid, pool, threshold); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        Future<?> right = pool.submit(() -> {
            try { sortRecursive(array, mid, end, pool, threshold); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        left.get();
        right.get();
        merge(array, start, mid, end);
    }

    // ==========================================================
    //  工具方法
    // ==========================================================
    private static void merge(int[] a, int lo, int mid, int hi) {
        int[] temp = new int[hi - lo];
        int i = lo, j = mid, k = 0;
        while (i < mid && j < hi) {
            temp[k++] = a[i] <= a[j] ? a[i++] : a[j++];
        }
        while (i < mid) temp[k++] = a[i++];
        while (j < hi)  temp[k++] = a[j++];
        System.arraycopy(temp, 0, a, lo, temp.length);
    }

    private static int[] generateRandomArray(int size) {
        int[] arr = new int[size];
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        for (int i = 0; i < size; i++) {
            arr[i] = rnd.nextInt();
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

    private static void verifySorted(int[] arr, String name) {
        for (int i = 1; i < arr.length; i++) {
            if (arr[i] < arr[i - 1]) {
                System.out.println("[ERROR] " + name + " 排序不正确! index=" + i);
                return;
            }
        }
        System.out.println("[OK] " + name + " 排序正确");
    }

    private static void printSpeedup(String name, long time, long baseline) {
        double speedup = baseline == 0 ? 0 : (double) baseline / time;
        System.out.printf("  %-24s : %6d ms  (相对串行 %.2fx)%n", name, time, speedup);
    }
}