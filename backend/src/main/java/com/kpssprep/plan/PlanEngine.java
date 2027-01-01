package com.kpssprep.plan;

import com.kpssprep.common.StudyType;
import com.kpssprep.subject.Priority;
import com.kpssprep.subject.ReviewSchedule;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Konuları günlere dağıtan kurallar (saf sınıf: DB/Spring yok). Aynı girdi her zaman aynı planı verir.
 *
 * Her gün sırayla: 1) tekrarı gelenler (haftanın en fazla yarısı), 2) denemede eksik çıkan konulara
 * soru çözümü, 3) yeni konular. Aynı anda en fazla iki konu
 * işlenir ve mümkünse farklı derslerden seçilir; böylece dersler dönüşümlü ilerler.
 */
final class PlanEngine {

    /** Bundan kısa parçalar göreve değmez: ne planlanır ne de konunun bitmesini engeller. */
    static final int MIN_BLOCK = 15;
    static final int MAX_BLOCK = 90;
    private static final int ACTIVE_TOPICS = 2;
    private static final int MAX_DAYS = 366 * 5;

    private PlanEngine() {
    }

    /** need: konunun toplam süresi, done: şimdiye kadar çalışılan. Liste ders ve konu sırasına göre gelmelidir. */
    record Learn(long topicId, long subjectId, int need, int done, Priority priority, boolean started,
                 boolean weak) {
        int left() { return need - done; }
    }

    record Review(long topicId, long subjectId, LocalDate due, int stage) {
    }

    /** Denemede eksik işaretlenen bitmiş konuya eklenecek soru çözümü. */
    record Boost(long topicId, long subjectId, int minutes) {
    }

    /** finished/total: ders başına biten ve toplam konu sayısı. occupied: o gün zaten dolu olan dakika. */
    record Input(LocalDate from, LocalDate detailUntil, int[] dayMinutes, int reviewMinutes, Map<LocalDate, Integer> occupied,
                 List<Learn> topics, List<Review> reviews, List<Boost> boosts, Map<Long, Integer> finished, Map<Long, Integer> total) {

        Input withDayMinutes(int[] minutes) {
            return new Input(from, detailUntil, minutes, reviewMinutes, occupied, topics, reviews, boosts, finished, total);
        }
    }

    record Block(LocalDate date, long topicId, long subjectId, StudyType type, int minutes) {
    }

    record Week(LocalDate start, Set<Long> subjectIds, Set<Long> newTopicIds, int reviews, int minutes) {
    }

    /** finish: son konunun bittiği gün; hesap ufkuna sığmıyorsa null. blocks yalnızca detailUntil'e kadardır. */
    record Result(List<Block> blocks, List<Week> weeks, LocalDate finish) {
    }

    private static final class Active {
        final Learn topic;
        int done;
        LocalDate last = LocalDate.MIN;

        Active(Learn t) {
            topic = t;
            done = t.done();
        }

        int left() { return topic.need() - done; }

        /** Sürenin ilk %60'ı konu çalışması, kalanı soru çözümü. */
        StudyType type() { return done * 10 >= topic.need() * 6 ? StudyType.PRACTICE : StudyType.LEARNING; }
    }

    private static final class WeekSum {
        final Set<Long> subjects = new LinkedHashSet<>();
        final Set<Long> topics = new LinkedHashSet<>();
        int reviews;
        int minutes;
    }

    static Result run(Input in) {
        List<Learn> waiting = new ArrayList<>(in.topics().stream().filter(t -> t.left() >= MIN_BLOCK).toList());
        List<Active> active = new ArrayList<>();
        List<Review> reviews = new ArrayList<>(in.reviews());
        List<Boost> boosts = new ArrayList<>(in.boosts().stream().filter(b -> b.minutes() >= MIN_BLOCK).toList());
        Map<Long, Integer> finished = new HashMap<>(in.finished());
        List<Block> blocks = new ArrayList<>();
        Map<LocalDate, WeekSum> weeks = new TreeMap<>();
        LocalDate finish = waiting.isEmpty() ? in.from() : null;

        int weekly = 0;
        for (int m : in.dayMinutes()) weekly += m;
        int reviewBudget = 0;

        LocalDate day = in.from();
        for (int i = 0; i < MAX_DAYS; i++, day = day.plusDays(1)) {
            if (finish != null && day.isAfter(in.detailUntil())) break;
            if (i == 0 || day.getDayOfWeek() == DayOfWeek.MONDAY) reviewBudget = Math.max(in.reviewMinutes(), weekly / 2);

            int free = in.dayMinutes()[day.getDayOfWeek().getValue() - 1] - in.occupied().getOrDefault(day, 0);
            if (free < MIN_BLOCK) continue;
            List<Block> today = new ArrayList<>();

            reviews.sort(Comparator.comparing(Review::due));
            for (Review r : List.copyOf(reviews)) {
                int minutes = Math.min(in.reviewMinutes(), free);
                if (r.due().isAfter(day) || minutes < MIN_BLOCK || reviewBudget < minutes) break;
                today.add(new Block(day, r.topicId(), r.subjectId(), StudyType.REVIEW, minutes));
                free -= minutes;
                reviewBudget -= minutes;
                reviews.remove(r);
                // Gelecek tahmini: tekrarın "Kolay" geçtiği varsayılır; gerçek cevap plan yenilenince dikkate alınır.
                ReviewSchedule.Result next = ReviewSchedule.afterReview(r.stage(), 5, day);
                reviews.add(new Review(r.topicId(), r.subjectId(), next.nextReviewOn(), next.stageAfter()));
            }

            if (!boosts.isEmpty() && free >= MIN_BLOCK) { // günde en fazla bir tane: yeni konulara da yer kalsın
                Boost b = boosts.removeFirst();
                int minutes = Math.min(b.minutes(), free);
                today.add(new Block(day, b.topicId(), b.subjectId(), StudyType.PRACTICE, minutes));
                free -= minutes;
                if (b.minutes() - minutes >= MIN_BLOCK) boosts.addFirst(new Boost(b.topicId(), b.subjectId(), b.minutes() - minutes));
            }

            Set<Long> usedToday = new HashSet<>();
            while (free >= MIN_BLOCK) {
                while (active.size() < ACTIVE_TOPICS && !waiting.isEmpty()) {
                    Learn next = choose(waiting, active, finished, in.total());
                    waiting.remove(next);
                    active.add(new Active(next));
                }
                if (active.isEmpty()) break;
                Active a = active.stream().min(Comparator.comparing((Active x) -> usedToday.contains(x.topic.topicId()))
                        .thenComparing(x -> x.last)).orElseThrow();
                int minutes = Math.min(a.left(), free >= MAX_BLOCK + MIN_BLOCK ? MAX_BLOCK : free);
                addMerged(today, new Block(day, a.topic.topicId(), a.topic.subjectId(), a.type(), minutes));
                a.done += minutes;
                a.last = day;
                free -= minutes;
                usedToday.add(a.topic.topicId());
                if (a.left() < MIN_BLOCK) {
                    active.remove(a);
                    finished.merge(a.topic.subjectId(), 1, Integer::sum);
                    reviews.add(new Review(a.topic.topicId(), a.topic.subjectId(), ReviewSchedule.firstReview(day), 0));
                    if (active.isEmpty() && waiting.isEmpty()) finish = day;
                }
            }

            if (today.isEmpty()) continue;
            if (!day.isAfter(in.detailUntil())) blocks.addAll(today);
            WeekSum w = weeks.computeIfAbsent(day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)), k -> new WeekSum());
            for (Block b : today) {
                w.minutes += b.minutes();
                if (b.type() == StudyType.REVIEW) w.reviews++;
                else {
                    w.subjects.add(b.subjectId());
                    w.topics.add(b.topicId());
                }
            }
        }
        return new Result(blocks, weeks.entrySet().stream()
                .map(e -> new Week(e.getKey(), e.getValue().subjects, e.getValue().topics, e.getValue().reviews, e.getValue().minutes))
                .toList(), finish);
    }

    /** Haftalık süre hangi katsayıyla artarsa konular hedefe yetişir? En fazla 4 kat denenir; yetmezse null. */
    static Integer requiredWeeklyMinutes(Input in, LocalDate target) {
        int weekly = 0;
        for (int m : in.dayMinutes()) weekly += m;
        for (int percent = 105; percent <= 400; percent += 5) {
            LocalDate f = run(in.withDayMinutes(scaled(in.dayMinutes(), percent))).finish();
            if (f != null && !f.isAfter(target)) return (weekly * percent / 100 + 4) / 5 * 5;
        }
        return null;
    }

    static int[] scaled(int[] minutes, int percent) {
        int[] out = new int[minutes.length];
        for (int i = 0; i < out.length; i++) out[i] = Math.min(1440, Math.round(minutes[i] * percent / 100f));
        return out;
    }

    private static Learn choose(List<Learn> waiting, List<Active> active, Map<Long, Integer> finished, Map<Long, Integer> total) {
        Set<Long> busy = new HashSet<>();
        active.forEach(a -> busy.add(a.topic.subjectId()));
        // min() eşitlikte ilk elemanı verir: aynı durumdaki konularda listedeki sıra korunur.
        return waiting.stream().min(Comparator.comparing((Learn t) -> busy.contains(t.subjectId()))
                .thenComparing(t -> !t.started())
                .thenComparing(t -> !t.weak())
                .thenComparing(Learn::priority, Comparator.reverseOrder())
                .thenComparingDouble(t -> finished.getOrDefault(t.subjectId(), 0) / (double) Math.max(1, total.getOrDefault(t.subjectId(), 1))))
                .orElseThrow();
    }

    private static void addMerged(List<Block> today, Block b) {
        for (int i = 0; i < today.size(); i++) {
            Block x = today.get(i);
            if (x.topicId() == b.topicId() && x.type() == b.type()) {
                today.set(i, new Block(x.date(), x.topicId(), x.subjectId(), x.type(), x.minutes() + b.minutes()));
                return;
            }
        }
        today.add(b);
    }
}
