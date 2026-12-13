package forkjoin;

import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.RecursiveAction;
import java.util.Arrays;

public class ParallelSort extends RecursiveAction {
    private final int[] array;
    private final int start, end;
    private static final int THRESHOLD = 100_000;

    public ParallelSort(int[] array, int start, int end) {
        this.array = array;
        this.start = start;
        this.end = end;
    }

    @Override
    protected void compute() {
        if (end - start <= THRESHOLD) {
            Arrays.sort(array, start, end);
            return;
        }
        int mid = start + (end - start) / 2;
        ParallelSort left = new ParallelSort(array, start, mid);
        ParallelSort right = new ParallelSort(array, mid, end);
        invokeAll(left, right);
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

    public static void main(String[] args) {
        int[] data = new int[10_000_000];
        ForkJoinPool pool = new ForkJoinPool();
        pool.invoke(new ParallelSort(data, 0, data.length));
    }
}