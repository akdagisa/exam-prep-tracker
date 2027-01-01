package com.kpssprep.plan;

import com.kpssprep.common.StudyType;
import com.kpssprep.plan.PlanStore.TaskRow;
import com.kpssprep.plan.PlanStore.TopicRow;
import com.kpssprep.subject.Priority;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PlanSummaryTest {

    private static final LocalDate WED = LocalDate.of(2027, 2, 3);

    private static TaskRow task(LocalDate d, long topic, StudyType type) {
        return new TaskRow(topic * 100 + d.getDayOfMonth(), d, topic, "Konu " + topic, type, 60);
    }

    private static TopicRow topic(long id, String status) {
        return new TopicRow(id, "Konu " + id, 1, "Ders", "#000000", status, Priority.MEDIUM, null, null, 0, true, 0, 0, false);
    }

    @Test
    void missedDay_saysWhereTheTopicWent() {
        List<TaskRow> after = List.of(task(WED, 1, StudyType.LEARNING), task(WED.plusDays(2), 2, StudyType.LEARNING));
        List<TaskRow> before = List.of(task(WED, 2, StudyType.LEARNING));
        assertThat(PlanSummary.lines(List.of(task(WED.minusDays(2), 1, StudyType.LEARNING)), before, before, after, Map.of(), WED))
                .containsExactly("1 Şubat Pazartesi günü çalışılamadı: Konu 1. Yeni günü: bugün.", "1 konunun günü değişti.");
    }

    @Test
    void manyMissedTasks_areNotListedOneByOne() {
        List<TaskRow> missed = java.util.stream.LongStream.rangeClosed(1, 5).mapToObj(i -> task(WED.minusDays(1), i, StudyType.LEARNING)).toList();
        assertThat(PlanSummary.lines(missed, List.of(), List.of(), List.of(), Map.of(), WED)).singleElement().asString().startsWith("5 görev yapılamadı.");
    }

    @Test
    void finishedEarly_andHardReview() {
        List<TaskRow> before = List.of(task(WED, 1, StudyType.LEARNING));
        List<TaskRow> after = List.of(task(WED, 2, StudyType.REVIEW));
        assertThat(PlanSummary.lines(List.of(), before, before, after, Map.of(1L, topic(1, "COMPLETED"), 2L, topic(2, "NEEDS_REVISION")), WED))
                .containsExactly("Konu 1 bitti, sıradaki konular öne geldi.", "Konu 2 tekrarda zorladı. Yeni tekrar: bugün.");
    }

    @Test
    void reviewPushedLater_isNotCalledHard() {
        List<TaskRow> before = List.of(task(WED, 2, StudyType.REVIEW));
        List<TaskRow> after = List.of(task(WED.plusDays(2), 2, StudyType.REVIEW));
        assertThat(PlanSummary.lines(List.of(), before, before, after, Map.of(2L, topic(2, "NEEDS_REVISION")), WED))
                .containsExactly("1 konunun günü değişti.");
    }

    @Test
    void weakTopicFromExam_isExplained() {
        List<TaskRow> after = List.of(task(WED.plusDays(1), 4, StudyType.PRACTICE));
        assertThat(PlanSummary.lines(List.of(), List.of(), List.of(), after, Map.of(4L, topic(4, "COMPLETED")), WED))
                .contains("Denemede eksik işaretlediğin Konu 4 için soru çözümü eklendi: 4 Şubat Perşembe.");
    }

    @Test
    void nothingChanged_nothingToSay() {
        List<TaskRow> same = List.of(task(WED, 1, StudyType.LEARNING));
        assertThat(PlanSummary.lines(List.of(), same, List.of(), same, Map.of(), WED)).isEmpty();
    }
}
