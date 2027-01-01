package com.kpssprep.plan;

import com.kpssprep.common.StudyType;
import com.kpssprep.plan.PlanEngine.Block;
import com.kpssprep.plan.PlanEngine.Input;
import com.kpssprep.plan.PlanEngine.Learn;
import com.kpssprep.plan.PlanEngine.Result;
import com.kpssprep.plan.PlanEngine.Review;
import com.kpssprep.subject.Priority;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class PlanEngineTest {

    private static final LocalDate MON = LocalDate.of(2027, 2, 1);
    private static final int[] DAYS = {90, 0, 80, 0, 80, 110, 0}; // haftada 6 saat

    private static Learn topic(long id, long subject, int done, boolean started) {
        return new Learn(id, subject, 150, done, Priority.MEDIUM, started, false);
    }

    private static Input input(List<Learn> topics, List<Review> reviews, Map<LocalDate, Integer> occupied) {
        return new Input(MON, MON.plusDays(13), DAYS, 30, occupied, topics, reviews, List.of(), Map.of(),
                topics.stream().collect(Collectors.toMap(Learn::subjectId, t -> 1, Integer::sum)));
    }

    @Test
    void neverExceedsDailyMinutes_andSkipsFreeDays() {
        List<Learn> many = new ArrayList<>();
        for (int i = 0; i < 40; i++) many.add(topic(i, i % 5, 0, false));
        Map<LocalDate, Integer> perDay = PlanEngine.run(input(many, List.of(), Map.of())).blocks().stream()
                .collect(Collectors.groupingBy(Block::date, Collectors.summingInt(Block::minutes)));

        assertThat(perDay).doesNotContainKey(MON.plusDays(1));
        perDay.forEach((d, m) -> assertThat(m).isBetween(1, DAYS[d.getDayOfWeek().getValue() - 1]));
    }

    @Test
    void existingTasksReduceTheFreeTime() {
        Result r = PlanEngine.run(input(List.of(topic(1, 1, 0, false)), List.of(), Map.of(MON, 90, MON.plusDays(2), 50)));
        assertThat(r.blocks()).noneMatch(b -> b.date().equals(MON));
        assertThat(r.blocks().getFirst()).isEqualTo(new Block(MON.plusDays(2), 1, 1, StudyType.LEARNING, 30));
    }

    @Test
    void startedTopicFirst_subjectsAlternate_practiceAtTheEnd() {
        Result r = PlanEngine.run(input(List.of(topic(1, 1, 0, false), topic(2, 2, 0, false), topic(3, 3, 30, true)), List.of(), Map.of()));
        assertThat(r.blocks().get(0).topicId()).isEqualTo(3);
        assertThat(r.blocks().get(1).topicId()).isNotEqualTo(3);
        assertThat(r.blocks().get(0).type()).isEqualTo(StudyType.LEARNING);
        List<Block> third = r.blocks().stream().filter(b -> b.topicId() == 3 && b.type() != StudyType.REVIEW).toList();
        assertThat(third.getLast().type()).isEqualTo(StudyType.PRACTICE);
        assertThat(third.stream().mapToInt(Block::minutes).sum()).isEqualTo(120); // kalan süre kadar
    }

    @Test
    void dueReviewsComeFirst_butTakeAtMostHalfTheWeek() {
        List<Review> due = new ArrayList<>();
        for (int i = 0; i < 20; i++) due.add(new Review(100 + i, 9, MON.minusDays(1), 3));
        Result r = PlanEngine.run(input(List.of(topic(1, 1, 0, false), topic(2, 2, 0, false)), due, Map.of()));

        assertThat(r.blocks().getFirst().type()).isEqualTo(StudyType.REVIEW);
        int firstWeek = r.blocks().stream().filter(b -> b.type() == StudyType.REVIEW && b.date().isBefore(MON.plusDays(7)))
                .mapToInt(Block::minutes).sum();
        assertThat(firstWeek).isBetween(150, 180);
    }

    @Test
    void finishedTopicGetsItsFirstReview() {
        Result r = PlanEngine.run(input(List.of(topic(1, 1, 100, true)), List.of(), Map.of()));
        assertThat(r.finish()).isEqualTo(MON);
        assertThat(r.blocks()).contains(new Block(MON.plusDays(2), 1, 1, StudyType.REVIEW, 30));
    }

    @Test
    void weeklyTimeNeededForAnEarlierTarget() {
        List<Learn> many = new ArrayList<>();
        for (int i = 0; i < 40; i++) many.add(topic(i, i % 5, 0, false));
        Input in = input(many, List.of(), Map.of());
        LocalDate finish = PlanEngine.run(in).finish();

        Integer needed = PlanEngine.requiredWeeklyMinutes(in, finish.minusWeeks(6));
        assertThat(needed).isGreaterThan(360);
        assertThat(PlanEngine.requiredWeeklyMinutes(in, MON.plusDays(3))).isNull(); // 4 katı bile yetmez
    }

    @Test
    void nothingLeftToLearn_finishesToday_andKeepsReviewing() {
        Result r = PlanEngine.run(input(List.of(), List.of(new Review(5, 1, MON.plusDays(3), 1)), Map.of()));
        assertThat(r.finish()).isEqualTo(MON);
        assertThat(r.blocks()).extracting(Block::type).containsOnly(StudyType.REVIEW);
    }

    @Test
    void weakInExam_finishedTopicGetsPractice_unfinishedTopicComesFirst() {
        List<Learn> topics = List.of(topic(1, 1, 0, false), new Learn(2, 2, 150, 0, Priority.LOW, false, true));
        Input in = new Input(MON, MON.plusDays(13), DAYS, 30, Map.of(), topics, List.of(), List.of(new PlanEngine.Boost(7, 3, 60), new PlanEngine.Boost(8, 3, 0)),
                Map.of(), Map.of(1L, 1, 2L, 1, 3L, 2));
        List<Block> blocks = PlanEngine.run(in).blocks();
        assertThat(blocks.get(0)).isEqualTo(new Block(MON, 7, 3, StudyType.PRACTICE, 60));
        assertThat(blocks.get(1).topicId()).isEqualTo(2);
        assertThat(blocks).noneMatch(b -> b.topicId() == 8); // zaten yeterince çözülmüş
    }
}
