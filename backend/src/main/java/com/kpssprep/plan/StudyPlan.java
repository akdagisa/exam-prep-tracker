package com.kpssprep.plan;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/** study_plan satırı. Kullanıcı başına en fazla bir plan vardır. */
record StudyPlan(LocalDate startDate, LocalDate targetDate, String dayMinutes, int highMinutes, int mediumMinutes,
                 int lowMinutes, int reviewMinutes, LocalDate pausedOn, LocalDate resumedOn, LocalDate renewedOn, String lastChange) {

    boolean paused() {
        return pausedOn != null;
    }

    static String join(List<Integer> minutes) {
        return minutes.stream().map(String::valueOf).collect(Collectors.joining(","));
    }

    int[] days() {
        return Arrays.stream(dayMinutes.split(",")).mapToInt(Integer::parseInt).toArray();
    }

    int weeklyMinutes() {
        return Arrays.stream(days()).sum();
    }
}
