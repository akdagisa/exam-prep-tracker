package com.kpssprep.planner;

import com.kpssprep.common.BusinessRuleException;
import com.kpssprep.common.CurrentUserProvider;
import com.kpssprep.common.StudyType;
import com.kpssprep.subject.SubjectLookup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StudyTaskServiceTest {

    @Mock StudyTaskRepository repository;
    @Mock SubjectLookup lookup;

    StudyTaskService service;

    @BeforeEach
    void setUp() {
        service = new StudyTaskService(repository, lookup, new CurrentUserProvider());
    }

    private StudyTask task(TaskStatus status, LocalDate date) {
        StudyTask t = new StudyTask();
        t.setUserId(1L);
        t.setTaskDate(date);
        t.setPlannedMinutes(60);
        t.setStudyType(StudyType.PRACTICE);
        t.setStatus(status);
        return t;
    }

    @Test
    void carryOverKeepsOriginalAndCreatesNewPlannedTask() {
        StudyTask original = task(TaskStatus.PLANNED, LocalDate.of(2026, 12, 18));
        when(repository.findByIdAndUserId(7L, 1L)).thenReturn(Optional.of(original));
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.carryOver(7L, LocalDate.of(2026, 12, 19));

        assertThat(original.getStatus()).isEqualTo(TaskStatus.CARRIED_OVER);
        ArgumentCaptor<StudyTask> saved = ArgumentCaptor.forClass(StudyTask.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getTaskDate()).isEqualTo(LocalDate.of(2026, 12, 19));
        assertThat(saved.getValue().getStatus()).isEqualTo(TaskStatus.PLANNED);
        assertThat(saved.getValue().getPlannedMinutes()).isEqualTo(60);
    }

    @Test
    void doneTaskCannotBeCarriedOver() {
        when(repository.findByIdAndUserId(7L, 1L)).thenReturn(Optional.of(task(TaskStatus.DONE, LocalDate.of(2026, 12, 18))));
        assertThatThrownBy(() -> service.carryOver(7L, LocalDate.of(2026, 12, 19)))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void carryOverMustMoveForward() {
        when(repository.findByIdAndUserId(7L, 1L)).thenReturn(Optional.of(task(TaskStatus.PLANNED, LocalDate.of(2026, 12, 18))));
        assertThatThrownBy(() -> service.carryOver(7L, LocalDate.of(2026, 12, 18)))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void plannedMinutesDerivedFromTimesWhenMissing() {
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        service.create(new TaskDtos.TaskRequest(null, null, LocalDate.of(2026, 12, 18),
                LocalTime.of(14, 0), LocalTime.of(15, 30), null, StudyType.LEARNING, null));

        ArgumentCaptor<StudyTask> saved = ArgumentCaptor.forClass(StudyTask.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getPlannedMinutes()).isEqualTo(90);
    }

    @Test
    void endTimeMustBeAfterStart() {
        assertThatThrownBy(() -> service.create(new TaskDtos.TaskRequest(null, null, LocalDate.of(2026, 12, 18),
                LocalTime.of(15, 0), LocalTime.of(14, 0), null, StudyType.LEARNING, null)))
                .isInstanceOf(BusinessRuleException.class);
    }

    private static TaskDtos.RecurringTaskRequest weekly(LocalDate from, LocalDate until, DayOfWeek... days) {
        return new TaskDtos.RecurringTaskRequest(
                new TaskDtos.TaskRequest(null, null, from, null, null, 60, StudyType.PRACTICE, null), Set.of(days), until);
    }

    @Test
    @SuppressWarnings("unchecked")
    void recurringTaskIsCreatedOnSelectedDaysAndSkipsExisting() {
        // 2027-01-04 pazartesi; 11 Ocak'ta aynı görev zaten var.
        when(lookup.resolveSubjectId(null, null)).thenReturn(null);
        when(repository.findByUserIdAndStatusAndTaskDateGreaterThanEqual(1L, TaskStatus.PLANNED, LocalDate.of(2027, 1, 2)))
                .thenReturn(List.of(task(TaskStatus.PLANNED, LocalDate.of(2027, 1, 11))));

        var result = service.createRecurring(weekly(LocalDate.of(2027, 1, 2), LocalDate.of(2027, 1, 18),
                DayOfWeek.MONDAY, DayOfWeek.FRIDAY));

        ArgumentCaptor<List<StudyTask>> saved = ArgumentCaptor.forClass(List.class);
        verify(repository).saveAll(saved.capture());
        assertThat(saved.getValue()).extracting(StudyTask::getTaskDate).containsExactly(
                LocalDate.of(2027, 1, 4), LocalDate.of(2027, 1, 8), LocalDate.of(2027, 1, 15), LocalDate.of(2027, 1, 18));
        assertThat(result).isEqualTo(new TaskDtos.RecurringResult(4, 1));
    }

    @Test
    void recurringRangeIsLimited() {
        LocalDate from = LocalDate.of(2027, 1, 4);
        assertThatThrownBy(() -> service.createRecurring(weekly(from, from.minusDays(1), DayOfWeek.MONDAY)))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> service.createRecurring(weekly(from, from.plusYears(2), DayOfWeek.MONDAY)))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> service.createRecurring(weekly(from, from.plusDays(1), DayOfWeek.SUNDAY)))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void deleteFollowingRemovesOnlySameTaskOnSameWeekday() {
        StudyTask first = task(TaskStatus.PLANNED, LocalDate.of(2027, 1, 4));
        StudyTask nextWeek = task(TaskStatus.PLANNED, LocalDate.of(2027, 1, 11));
        StudyTask otherDay = task(TaskStatus.PLANNED, LocalDate.of(2027, 1, 12));
        StudyTask otherContent = task(TaskStatus.PLANNED, LocalDate.of(2027, 1, 18));
        otherContent.setPlannedMinutes(90);
        when(repository.findByIdAndUserId(7L, 1L)).thenReturn(Optional.of(first));
        when(repository.findByUserIdAndStatusAndTaskDateGreaterThanEqual(1L, TaskStatus.PLANNED, first.getTaskDate()))
                .thenReturn(List.of(first, nextWeek, otherDay, otherContent));

        assertThat(service.deleteFollowing(7L).deleted()).isEqualTo(2);
        verify(repository).deleteAll(List.of(first, nextWeek));
    }
}
