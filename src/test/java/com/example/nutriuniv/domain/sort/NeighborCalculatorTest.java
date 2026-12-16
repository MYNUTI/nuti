package com.example.nutriuniv.domain.sort;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 영양 성분 비슷함 (정렬 명세 12-07). */
class NeighborCalculatorTest {

    private static final double N = Double.NaN;

    // 열량, 탄수화물, 단백질, 지방, 나트륨, 당류, 트랜스지방, 포화지방, 콜레스테롤, 식이섬유
    private static final double[][] ROWS = {
            {400, 50, 20, 15, 300, 20, 0, 5, 10, 3},     // 0
            {410, 52, 21, 15, 310, 21, 0, 5, 10, N},     // 1 — 0과 거의 같다(식이섬유 없음)
            {150, 10, 35, 3, 90, 2, 0, 1, 3, 10},        // 2 — 많이 다르다
            {N, 50, 20, 15, 300, 20, 0, 5, 10, 3},       // 3 — 열량이 없다
    };

    @Test
    void 가까울수록_크고_0과_1_사이() {
        double[] scales = NeighborCalculator.scales(ROWS);
        double near = NeighborCalculator.similarity(ROWS[0], ROWS[1], scales);
        double far = NeighborCalculator.similarity(ROWS[0], ROWS[2], scales);
        assertTrue(near > far);
        assertTrue(near > 0 && near < 1);
        assertTrue(far > 0 && far < 1);
        assertEquals(1.0, NeighborCalculator.similarity(ROWS[0], ROWS[0], scales), 1e-12);
    }

    @Test
    void 빈_성분은_0으로_채우지_않고_두_제품에_다_있는_성분만으로_잰다() {
        double[] scales = NeighborCalculator.scales(ROWS);
        double[] a = ROWS[0].clone();
        double[] b = ROWS[1].clone();
        double withMissingFiber = NeighborCalculator.similarity(a, b, scales);
        b[9] = 0;                                         // 식이섬유를 0으로 채우면 달라진다
        assertNotEquals(withMissingFiber, NeighborCalculator.similarity(a, b, scales), 1e-9);
    }

    @Test
    void 열량_탄수화물_단백질_지방_중_하나라도_빈_제품은_다른_제품과_0() {
        double[] scales = NeighborCalculator.scales(ROWS);
        assertEquals(0.0, NeighborCalculator.similarity(ROWS[0], ROWS[3], scales), 0.0);
        assertEquals(0.0, NeighborCalculator.similarity(ROWS[3], ROWS[0], scales), 0.0);
        assertTrue(NeighborCalculator.top(ROWS, 3, 10, scales).isEmpty(), "이웃이 없다(자기 자신 1은 부르는 쪽이 넣는다)");
    }

    @Test
    void 이웃은_비슷한_순_k개_자기_자신과_0은_뺀다() {
        double[] scales = NeighborCalculator.scales(ROWS);
        List<NeighborCalculator.Neighbor> top = NeighborCalculator.top(ROWS, 0, 10, scales);
        assertEquals(List.of(1, 2), top.stream().map(NeighborCalculator.Neighbor::index).toList());
        assertEquals(1, NeighborCalculator.top(ROWS, 0, 1, scales).size());
        assertEquals(1, NeighborCalculator.top(ROWS, 0, 1, scales).get(0).index());
    }

    @Test
    void 값이_다_같은_성분은_크기를_맞출_수_없어_쓰지_않는다() {
        double[] scales = NeighborCalculator.scales(ROWS);
        assertTrue(Double.isNaN(scales[6]), "트랜스지방이 모두 0");
        assertFalse(Double.isNaN(scales[0]));
    }
}