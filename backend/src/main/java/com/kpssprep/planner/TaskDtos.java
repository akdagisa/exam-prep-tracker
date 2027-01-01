package com.kpssprep.planner;

import com.kpssprep.common.StudyType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Set;

public final class TaskDtos {

    private TaskDtos() {
    }

    public record TaskResponse(
            Long id, LocalDate taskDate, LocalTime startTime, LocalTime endTime,
            Long subjectId, String subjectName, String subjectColor,
            Long topicId, String topicName,
            int plannedMinutes, long actualMinutes,
            StudyType studyType, TaskStatus status, Long carriedFromTaskId, String notes,
            /** true: görevi çalışma planı ekledi. */
            boolean autoPlanned
    ) {
    }

    public record TaskRequest(
            Long subjectId,
            Long topicId,
            @NotNull(message = "Tarih zorunlu") LocalDate taskDate,
            LocalTime startTime,
            LocalTime endTime,
            /** Boş bırakılırsa başlangıç/bitiş saatinden hesaplanır. */
            @Min(1) @Max(1440) Integer plannedMinutes,
            @NotNull(message = "Çalışma türü zorunlu") StudyType studyType,
            String notes
    ) {
    }

    /** Aynı görevin seçilen haftanın günlerinde, son tarihe kadar (dahil) tekrarlanması. */
    public record RecurringTaskRequest(
            @NotNull @Valid TaskRequest task,
            @NotEmpty(message = "En az bir gün seçilmeli") Set<@NotNull DayOfWeek> weekdays,
            @NotNull(message = "Tekrarın biteceği tarih zorunlu") LocalDate until
    ) {
    }

    /** skipped: o günde aynı planlı görev zaten olduğu için eklenmeyenler. */
    public record RecurringResult(int created, int skipped) {
    }

    public record DeletedResult(int deleted) {
    }

    public record StatusRequest(@NotNull TaskStatus status) {
    }

    public record CarryOverRequest(@NotNull(message = "Hedef tarih zorunlu") LocalDate targetDate) {
    }
}
