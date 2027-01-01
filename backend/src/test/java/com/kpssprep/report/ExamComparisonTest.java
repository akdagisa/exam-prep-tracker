package com.kpssprep.report;

import com.kpssprep.report.ReportService.ExamRow;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ExamComparisonTest {

    private static ExamRow row(long id, long typeId) {
        return new ExamRow(id, "D" + id, LocalDate.of(2026, 12, 1), typeId, BigDecimal.TEN);
    }

    @Test
    void previousExamIsSearchedWithinSameType() {
        var rows = List.of(row(1, 1), row(2, 2), row(3, 1));
        assertThat(ReportService.previousOfSameType(rows, 2).id()).isEqualTo(1L);
        assertThat(ReportService.previousOfSameType(rows, 1)).isNull();
        assertThat(ReportService.previousOfSameType(rows, 0)).isNull();
    }
}
