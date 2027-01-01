package com.kpssprep.dashboard;

import com.kpssprep.mockexam.ExamDtos.MockExamResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DashboardServiceTest {

    @Test
    void goalPercent() {
        assertThat(DashboardService.goalPercent(180, 360)).isEqualTo(50);
        assertThat(DashboardService.goalPercent(0, 360)).isZero();
        assertThat(DashboardService.goalPercent(540, 360)).isEqualTo(150); // hedef aşılabilir
        assertThat(DashboardService.goalPercent(100, 0)).isZero();
    }

    private static MockExamResponse exam(long id, long typeId) {
        return new MockExamResponse(id, "Deneme " + id, LocalDate.of(2026, 12, 1), typeId, "Tür " + typeId,
                BigDecimal.valueOf(4), null, List.of(), 0, 0, 0, BigDecimal.ZERO, null, null, List.of());
    }

    @Test
    void examsOfDifferentTypeAreNotCompared() {
        var list = List.of(exam(4, 1), exam(3, 2), exam(2, 1), exam(1, 2));
        assertThat(DashboardService.sameTypeAsLatest(list)).extracting(MockExamResponse::id).containsExactly(4L, 2L);
        assertThat(DashboardService.sameTypeAsLatest(List.of())).isEmpty();
    }
}
