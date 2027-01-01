package com.kpssprep.plan;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.kpssprep.plan.PlanStore.TaskRow;

import java.time.LocalDate;
import java.util.List;

/**
 * Bir yenilemenin özeti ve geri alma bilgisi; study_plan.last_change içinde JSON olarak durur.
 * removed: silinen görevlerin içeriği, inserted: eklenenlerin id'leri, missed/done: durumu değişen eski görevler.
 */
record PlanChange(LocalDate date, List<String> lines, List<Long> missed, List<Long> done, List<TaskRow> removed, List<Long> inserted) {

    @JsonIgnore
    boolean empty() {
        return missed.isEmpty() && removed.isEmpty() && inserted.isEmpty();
    }
}
