package com.example.nutriuniv.domain.sort;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

/**
 * 영양 성분 비슷함 (정렬 명세 12-07 「비슷함」) — 순수 함수. 같은 중분류 안에서만 부른다(다른 중분류는 0).
 * <ul>
 *   <li>100g(음료 100mL)당 10가지: 열량 · 탄수화물 · 단백질 · 지방 · 나트륨 · 당류 · 트랜스지방 · 포화지방 · 콜레스테롤 · 식이섬유.
 *       빈 값은 NaN 으로 넘긴다(0으로 채우지 않는다)</li>
 *   <li>단위가 달라 성분마다 그 중분류의 표준편차로 나눠 크기를 맞춘다. 표준편차가 0이거나 구할 수 없는 성분은 쓰지 않는다</li>
 *   <li>두 제품에 다 있는 성분만으로 잰다: 거리 = √(성분별 차이² 의 평균), 비슷함 = 1 / (1 + 거리) — 0~1, 같으면 1</li>
 *   <li>열량 · 탄수화물 · 단백질 · 지방 중 하나라도 빈 제품은 다른 제품과의 비슷함이 0 (자기 자신은 1 · 12-07)</li>
 * </ul>
 */
public final class NeighborCalculator {

    /** 성분 순서 — 앞 4개가 반드시 있어야 하는 성분. */
    public static final String[] COLUMNS = {
            "calories_per_100g", "carbohydrate_per_100g", "protein_per_100g", "fat_per_100g",
            "sodium_per_100g", "sugar_per_100g", "trans_fat_per_100g", "saturated_fat_per_100g",
            "cholesterol_per_100g", "fiber_per_100g"};
    static final int CORE = 4;

    public record Neighbor(int index, double sim) {}

    private NeighborCalculator() {}

    /** 성분마다 표준편차(빈 값 제외). 값이 2개 미만이거나 0이면 NaN — 그 성분은 쓰지 않는다. */
    public static double[] scales(double[][] rows) {
        int m = COLUMNS.length;
        double[] out = new double[m];
        for (int j = 0; j < m; j++) {
            double sum = 0, sq = 0;
            int n = 0;
            for (double[] r : rows) {
                double v = r[j];
                if (Double.isNaN(v)) continue;
                sum += v;
                sq += v * v;
                n++;
            }
            if (n < 2) {
                out[j] = Double.NaN;
                continue;
            }
            double mean = sum / n;
            double var = Math.max(0, sq / n - mean * mean);
            double sd = Math.sqrt(var);
            out[j] = sd > 1e-12 ? sd : Double.NaN;
        }
        return out;
    }

    public static boolean missingCore(double[] r) {
        for (int j = 0; j < CORE; j++) if (Double.isNaN(r[j])) return true;
        return false;
    }

    /** 두 제품의 비슷함(0~1). 같은 행이면 부르는 쪽이 1로 둔다. */
    public static double similarity(double[] a, double[] b, double[] scales) {
        if (missingCore(a) || missingCore(b)) return 0;
        double sum = 0;
        int n = 0;
        for (int j = 0; j < COLUMNS.length; j++) {
            if (Double.isNaN(a[j]) || Double.isNaN(b[j]) || Double.isNaN(scales[j])) continue;
            double d = (a[j] - b[j]) / scales[j];
            sum += d * d;
            n++;
        }
        if (n == 0) return 0;
        return 1.0 / (1.0 + Math.sqrt(sum / n));
    }

    /** target 과 가장 비슷한 k 개(자기 자신 제외, 비슷함 0 제외) — 비슷함 높은 순, 같으면 앞 행. */
    public static List<Neighbor> top(double[][] rows, int target, int k, double[] scales) {
        if (k < 1 || missingCore(rows[target])) return List.of();
        Comparator<Neighbor> worstFirst = Comparator.comparingDouble(Neighbor::sim)
                .thenComparing(Comparator.comparingInt(Neighbor::index).reversed());
        PriorityQueue<Neighbor> heap = new PriorityQueue<>(k + 1, worstFirst);
        for (int i = 0; i < rows.length; i++) {
            if (i == target) continue;
            double s = similarity(rows[target], rows[i], scales);
            if (s <= 0) continue;
            heap.add(new Neighbor(i, s));
            if (heap.size() > k) heap.poll();
        }
        List<Neighbor> out = new ArrayList<>(heap);
        out.sort(worstFirst.reversed());
        return out;
    }
}