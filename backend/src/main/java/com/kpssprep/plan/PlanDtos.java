package com.kpssprep.plan;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

public final class PlanDtos {

    private PlanDtos() {
    }

    /** dayMinutes: pazartesiden pazara 7 değer; 0 = o gün çalışılmaz. excludedTopicIds: plan dışı bırakılan konular. */
    public record PlanRequest(
            @NotNull(message = "Başlangıç tarihi zorunlu") LocalDate startDate,
            @NotNull(message = "Bitiş tarihi zorunlu") LocalDate targetDate,
            @NotNull @Size(min = 7, max = 7) List<@NotNull @Min(0) @Max(900) Integer> dayMinutes,
            @NotNull @Min(30) @Max(6000) Integer highMinutes,
            @NotNull @Min(30) @Max(6000) Integer mediumMinutes,
            @NotNull @Min(30) @Max(6000) Integer lowMinutes,
            @NotNull @Min(15) @Max(120) Integer reviewMinutes,
            @NotNull Set<@NotNull Long> excludedTopicIds
    ) {
    }

    /** finish null: konular hesap ufkunda bitmiyor. requiredWeeklyMinutes yalnızca geç kalınıyorsa doludur. */
    public record Forecast(LocalDate finish, boolean onTime, int weeklyMinutes, Integer requiredWeeklyMinutes) {
    }

    /** Son 4 haftada planlanan sürenin yüzde kaçı çalışıldı ve böyle giderse konular ne zaman biter. */
    public record Tempo(int percent, int plannedMinutes, int actualMinutes, LocalDate finish, boolean onTime) {
    }

    public record TopicRef(long id, String name, String subjectName, String subjectColor) {
    }

    public record WeekResponse(LocalDate start, int minutes, int reviews, List<TopicRef> topics) {
    }

    /** Planlanan süresi dolan ama "tamamlandı" denmemiş konu: bitti mi, sürecek mi, kullanıcı söyler. */
    public record ConfirmTopic(long id, String name, String subjectName, String subjectColor, int studiedMinutes) {
    }

    /** Son yenilemenin özeti. canUndo yalnızca aynı gün true olur. */
    public record ChangeResponse(LocalDate date, List<String> lines, boolean canUndo) {
    }

    public record RefreshResult(boolean changed) {
    }

    public record PlanResponse(PlanRequest settings, int finishedTopics, int totalTopics, Forecast forecast, Tempo tempo,
                               LocalDate detailUntil, List<WeekResponse> nextWeeks, List<ConfirmTopic> toConfirm,
                               LocalDate pausedOn, ChangeResponse change) {
    }
}
