package com.kpssprep.analysis;

import com.kpssprep.analysis.NextTopicPicker.Candidate;
import com.kpssprep.analysis.NextTopicPicker.Pick;
import com.kpssprep.subject.Priority;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class NextTopicPickerTest {

    private static Candidate topic(long id, long subject, String status, Priority p) {
        return new Candidate(id, subject, status, p);
    }

    @Test
    void worksWithoutAnyStudyData_onePerSubject_highPriorityFirst() {
        var picks = NextTopicPicker.pick(List.of(
                topic(1, 1, "NOT_STARTED", Priority.MEDIUM), topic(2, 1, "NOT_STARTED", Priority.MEDIUM),
                topic(3, 2, "NOT_STARTED", Priority.MEDIUM), topic(4, 2, "NOT_STARTED", Priority.HIGH)), 5);
        assertThat(picks).extracting(Pick::topicId).containsExactly(4L, 1L);
        assertThat(picks.getFirst().reason()).contains("Yüksek öncelikli").contains("0 / 2");
    }

    @Test
    void unfinishedTopicComesFirst_thenLeastAdvancedSubject() {
        var picks = NextTopicPicker.pick(List.of(
                topic(1, 1, "COMPLETED", Priority.MEDIUM), topic(2, 1, "NOT_STARTED", Priority.MEDIUM),
                topic(3, 2, "NOT_STARTED", Priority.MEDIUM),
                topic(4, 3, "NOT_STARTED", Priority.HIGH), topic(5, 3, "IN_PROGRESS", Priority.LOW)), 5);
        assertThat(picks).extracting(Pick::topicId).containsExactly(5L, 3L, 2L);
    }

    @Test
    void finishedSubjectsGiveNothing_andLimitIsRespected() {
        assertThat(NextTopicPicker.pick(List.of(topic(1, 1, "COMPLETED", Priority.HIGH)), 5)).isEmpty();
        assertThat(NextTopicPicker.pick(List.of(
                topic(1, 1, "NOT_STARTED", Priority.LOW), topic(2, 2, "NOT_STARTED", Priority.LOW)), 1)).hasSize(1);
    }
}
