package com.kpssprep.plan;

import com.kpssprep.common.StudyType;
import com.kpssprep.plan.PlanStore.TaskRow;
import com.kpssprep.plan.PlanStore.TopicRow;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Yenilemede ne değiştiğini kullanıcıya anlatan kısa cümleler (saf sınıf: DB/Spring yok). */
final class PlanSummary {

    private static final int MAX_NAMED = 3;
    private static final Locale TR = Locale.of("tr");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMMM EEEE", TR);

    private PlanSummary() {
    }

    static List<String> lines(List<TaskRow> missed, List<TaskRow> before, List<TaskRow> removed, List<TaskRow> after,
                              Map<Long, TopicRow> topics, LocalDate today) {
        Map<Long, LocalDate> firstBefore = first(before);
        Map<Long, LocalDate> firstAfter = first(after);
        List<String> out = new ArrayList<>();
        Set<Long> told = new LinkedHashSet<>();

        Map<Long, TaskRow> missedTopics = new LinkedHashMap<>();
        missed.forEach(t -> missedTopics.putIfAbsent(t.topicId(), t));
        if (missedTopics.size() > MAX_NAMED) {
            out.add(missed.size() + " görev yapılamadı. Birikmesin diye kalan konular bugünden itibaren yeniden dağıtıldı.");
        } else {
            missedTopics.values().forEach(t -> out.add(t.date().format(DAY) + " günü çalışılamadı: " + t.topicName()
                    + (firstAfter.containsKey(t.topicId()) ? ". Yeni günü: " + day(firstAfter.get(t.topicId()), today) + "." : ". Sonraki haftalara kaldı.")));
        }
        told.addAll(missedTopics.keySet());

        for (TaskRow t : removed) {
            TopicRow topic = topics.get(t.topicId());
            if (t.type() != StudyType.REVIEW && topic != null && topic.finished() && told.add(t.topicId())) {
                out.add(t.topicName() + " bitti, sıradaki konular öne geldi.");
            }
        }
        for (TaskRow t : after) {
            TopicRow topic = topics.get(t.topicId());
            if (t.type() == StudyType.PRACTICE && topic != null && topic.finished()
                    && before.stream().noneMatch(b -> b.topicId() == t.topicId() && b.type() == StudyType.PRACTICE) && told.add(t.topicId())) {
                out.add("Denemede eksik işaretlediğin " + t.topicName() + " için soru çözümü eklendi: " + day(t.date(), today) + ".");
            }
        }

        for (TaskRow t : after) {
            TopicRow topic = topics.get(t.topicId());
            if (t.type() == StudyType.REVIEW && topic != null && "NEEDS_REVISION".equals(topic.status())
                    // Yalnızca tekrar öne geldiyse: günü ileri kayan tekrar "zorladı" demek değildir.
                    && before.stream().noneMatch(b -> b.topicId() == t.topicId() && b.type() == StudyType.REVIEW && !b.date().isAfter(t.date())) && told.add(t.topicId())) {
                out.add(t.topicName() + " tekrarda zorladı. Yeni tekrar: " + day(t.date(), today) + ".");
            }
        }

        List<String> later = new ArrayList<>();
        int moved = 0;
        for (Map.Entry<Long, LocalDate> e : firstBefore.entrySet()) {
            if (told.contains(e.getKey())) continue;
            LocalDate now = firstAfter.get(e.getKey());
            if (now == null) later.add(name(before, e.getKey()));
            else if (!now.equals(e.getValue())) moved++;
        }
        if (moved > 0) out.add(moved + " konunun günü değişti.");
        if (!later.isEmpty()) {
            out.add(later.size() <= MAX_NAMED ? String.join(", ", later) + " sonraki haftalara kaydı." : later.size() + " konu sonraki haftalara kaydı.");
        }

        LocalDate lastBefore = before.isEmpty() ? null : before.getLast().date();
        if (!after.isEmpty() && (lastBefore == null || after.getLast().date().isAfter(lastBefore.plusDays(3)))) {
            out.add(after.getLast().date().format(DAY) + " gününe kadar yeni görevler eklendi.");
        }
        if (out.isEmpty() && !before.equals(after)) out.add("Görevlerin süreleri güncellendi.");
        return out;
    }

    private static String day(LocalDate d, LocalDate today) {
        return d.equals(today) ? "bugün" : d.format(DAY);
    }

    private static Map<Long, LocalDate> first(List<TaskRow> tasks) {
        Map<Long, LocalDate> map = new LinkedHashMap<>();
        tasks.forEach(t -> map.putIfAbsent(t.topicId(), t.date()));
        return map;
    }

    private static String name(List<TaskRow> tasks, long topicId) {
        return tasks.stream().filter(t -> t.topicId() == topicId).findFirst().orElseThrow().topicName();
    }
}
