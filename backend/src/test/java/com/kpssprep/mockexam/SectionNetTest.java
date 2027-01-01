package com.kpssprep.mockexam;

import com.kpssprep.subject.ExamSection;
import com.kpssprep.subject.Subject;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SectionNetTest {

    private static Subject subject(ExamSection section) {
        Subject s = new Subject();
        s.setSection(section);
        return s;
    }

    @Test
    void netsAreSummedPerSection() {
        var subjects = Map.of(1L, subject(ExamSection.GY), 2L, subject(ExamSection.GY), 3L, subject(ExamSection.GK), 4L, subject(null));
        var results = List.of(new MockExamResult(1L, 20, 3, 0), new MockExamResult(2L, 10, 1, 0),
                new MockExamResult(3L, 15, 2, 0), new MockExamResult(4L, 5, 0, 0));
        BigDecimal four = BigDecimal.valueOf(4);

        assertThat(MockExamService.sectionNet(results, subjects, ExamSection.GY, four)).isEqualByComparingTo("29"); // 30 - 4/4
        assertThat(MockExamService.sectionNet(results, subjects, ExamSection.GK, four)).isEqualByComparingTo("14.5");
    }

    @Test
    void sectionWithoutSubjectsHasNoNet() {
        assertThat(MockExamService.sectionNet(List.of(new MockExamResult(3L, 15, 2, 0)), Map.of(3L, subject(ExamSection.GK)),
                ExamSection.GY, BigDecimal.valueOf(4))).isNull();
    }
}
