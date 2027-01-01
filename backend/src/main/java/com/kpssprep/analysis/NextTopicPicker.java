package com.kpssprep.analysis;

import com.kpssprep.subject.Priority;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * "Sırada hangi konu var?" sorusunun cevabı. Çalışma verisi olmadan da çalışır (saf sınıf: DB/Spring yok).
 *
 * Her dersten en fazla bir konu seçilir: önce yarım kalan, yoksa başlanmamışlardan önceliği en yüksek ve listede
 * en üstte olan. Sonra adaylar sıralanır: yarım kalanlar, yüksek öncelikliler, en az ilerlenmiş dersler.
 */
final class NextTopicPicker {

    private NextTopicPicker() {
    }

    /** Liste, ders ve konu sırasına göre gelmelidir. */
    record Candidate(long topicId, long subjectId, String status, Priority priority) {
    }

    record Pick(long topicId, String reason) {
    }

    private record Ranked(Candidate c, int finished, int total) {
        boolean started() { return "IN_PROGRESS".equals(c.status()); }

        String reason() {
            String base = started() ? "Başladın, henüz tamamlamadın" : c.priority() == Priority.HIGH ? "Yüksek öncelikli" : "Listede sıradaki konu";
            return base + " · bu derste biten konu: " + finished + " / " + total;
        }
    }

    static List<Pick> pick(List<Candidate> topics, int limit) {
        Map<Long, List<Candidate>> bySubject = new LinkedHashMap<>();
        for (Candidate t : topics) bySubject.computeIfAbsent(t.subjectId(), k -> new ArrayList<>()).add(t);

        List<Ranked> ranked = new ArrayList<>();
        bySubject.values().forEach(list -> {
            int finished = (int) list.stream().filter(t -> "COMPLETED".equals(t.status()) || "NEEDS_REVISION".equals(t.status())).count();
            // min() eşitlikte ilk elemanı verir: aynı öncelikte listedeki sıra korunur.
            list.stream().filter(t -> "IN_PROGRESS".equals(t.status()) || "NOT_STARTED".equals(t.status()))
                    .min(Comparator.comparing((Candidate t) -> !"IN_PROGRESS".equals(t.status()))
                            .thenComparing(Candidate::priority, Comparator.reverseOrder()))
                    .ifPresent(t -> ranked.add(new Ranked(t, finished, list.size())));
        });
        ranked.sort(Comparator.comparing((Ranked r) -> !r.started())
                .thenComparing(r -> r.c().priority(), Comparator.reverseOrder())
                .thenComparingDouble(r -> (double) r.finished() / r.total()));
        return ranked.stream().limit(limit).map(r -> new Pick(r.c().topicId(), r.reason())).toList();
    }
}
