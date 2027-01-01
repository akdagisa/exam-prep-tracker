package com.kpssprep.plan;

import com.kpssprep.common.BusinessRuleException;
import com.kpssprep.common.CurrentUserProvider;
import com.kpssprep.common.NotFoundException;
import com.kpssprep.plan.PlanDtos.ConfirmTopic;
import com.kpssprep.plan.PlanDtos.Forecast;
import com.kpssprep.plan.PlanDtos.PlanRequest;
import com.kpssprep.plan.PlanDtos.PlanResponse;
import com.kpssprep.plan.PlanDtos.TopicRef;
import com.kpssprep.plan.PlanDtos.WeekResponse;
import com.kpssprep.plan.PlanEngine.Block;
import com.kpssprep.plan.PlanEngine.Input;
import com.kpssprep.plan.PlanEngine.Learn;
import com.kpssprep.plan.PlanEngine.Result;
import com.kpssprep.plan.PlanEngine.Review;
import com.kpssprep.plan.PlanStore.TaskRow;
import com.kpssprep.plan.PlanStore.TopicRow;
import com.kpssprep.settings.SettingsService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Çalışma planı: konuları {@link PlanEngine} ile dağıtır, yalnızca önündeki iki haftayı göreve çevirir.
 * Kullanıcının kendi görevlerine, yapılmış işlere ve çalışma kayıtlarına hiç dokunmaz.
 */
@Service
public class PlanService {

    private static final int NEXT_WEEKS = 6;

    private final PlanStore store;
    private final SettingsService settings;
    private final CurrentUserProvider currentUser;

    public PlanService(PlanStore store, SettingsService settings, CurrentUserProvider currentUser) {
        this.store = store;
        this.settings = settings;
        this.currentUser = currentUser;
    }

    @Transactional(readOnly = true)
    public Optional<PlanResponse> get() {
        long user = currentUser.userId();
        return store.find(user).map(p -> respond(user, p, settings.today()));
    }

    /** Kaydetmeden hesaplar: kurulum ekranında "yetişir mi?" sorusu hemen cevaplanır. */
    @Transactional(readOnly = true)
    public Forecast preview(PlanRequest req) {
        LocalDate today = settings.today();
        StudyPlan p = toPlan(req, today);
        Input in = input(currentUser.userId(), p, today, req.excludedTopicIds());
        return forecast(p, in, PlanEngine.run(in));
    }

    @Transactional
    public PlanResponse save(PlanRequest req) {
        long user = currentUser.userId();
        LocalDate today = settings.today();
        StudyPlan p = toPlan(req, today);
        store.save(user, p);
        store.setExcluded(user, req.excludedTopicIds());
        rebuild(user, p, today);
        return respond(user, p, today);
    }

    /** Planı ve yapılmamış plan görevlerini kaldırır; yapılanlar ve kullanıcının görevleri kalır. */
    @Transactional
    public void delete() {
        long user = currentUser.userId();
        store.lock(user).orElseThrow(() -> new NotFoundException("Çalışma planı bulunamadı."));
        store.deleteTasks(user, store.replaceable(user, LocalDate.of(2000, 1, 1), LocalDate.of(9999, 1, 1)).stream().map(TaskRow::id).toList());
        store.delete(user);
    }

    // ------------------------------------------------------------------ hesap

    /** Gelecekteki plan görevlerini yeni hesaba eşitler. Değişmeyen görevin satırı yerinde kalır. */
    private void rebuild(long user, StudyPlan p, LocalDate today) {
        List<Block> wanted = new ArrayList<>(PlanEngine.run(input(user, p, today, null)).blocks());
        List<Long> removed = new ArrayList<>();
        for (TaskRow old : store.replaceable(user, today, LocalDate.of(9999, 1, 1))) {
            if (!wanted.removeIf(b -> same(b, old))) removed.add(old.id());
        }
        store.deleteTasks(user, removed);
        wanted.forEach(b -> store.insert(user, b));
        store.markRenewed(user, today);
    }

    private static boolean same(Block b, TaskRow t) {
        return b.date().equals(t.date()) && b.topicId() == t.topicId() && b.type() == t.type() && b.minutes() == t.minutes();
    }

    private Input input(long user, StudyPlan p, LocalDate today, Set<Long> excluded) {
        LocalDate from = p.startDate().isAfter(today) ? p.startDate() : today;
        List<Learn> learn = new ArrayList<>();
        List<Review> reviews = new ArrayList<>();
        Map<Long, Integer> finished = new HashMap<>();
        Map<Long, Integer> total = new HashMap<>();
        for (TopicRow t : store.topics(user, today)) {
            if (excluded == null ? !t.inPlan() : excluded.contains(t.id())) continue;
            total.merge(t.subjectId(), 1, Integer::sum);
            if (t.finished()) {
                finished.merge(t.subjectId(), 1, Integer::sum);
                if (t.nextReviewOn() != null && !t.reviewReserved()) {
                    reviews.add(new Review(t.id(), t.subjectId(), t.nextReviewOn(), t.reviewStage()));
                }
            } else {
                learn.add(new Learn(t.id(), t.subjectId(), need(p, t), t.studied() + t.reserved(), t.priority(),
                        "IN_PROGRESS".equals(t.status())));
            }
        }
        return new Input(from, detailUntil(from), p.days(), p.reviewMinutes(), store.occupied(user, today), learn, reviews, finished, total);
    }

    private static int need(StudyPlan p, TopicRow t) {
        if (t.estimatedMinutes() != null) return t.estimatedMinutes();
        return switch (t.priority()) {
            case HIGH -> p.highMinutes();
            case MEDIUM -> p.mediumMinutes();
            case LOW -> p.lowMinutes();
        };
    }

    /** Görevler bu haftanın ve gelecek haftanın sonuna kadar yazılır. */
    private static LocalDate detailUntil(LocalDate from) {
        return from.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusDays(13);
    }

    // ------------------------------------------------------------------ cevap

    private PlanResponse respond(long user, StudyPlan p, LocalDate today) {
        List<TopicRow> all = store.topics(user, today);
        List<TopicRow> inPlan = all.stream().filter(TopicRow::inPlan).toList();
        Map<Long, TopicRow> byId = all.stream().collect(Collectors.toMap(TopicRow::id, Function.identity()));
        Input in = input(user, p, today, null);
        Result r = PlanEngine.run(in);
        return new PlanResponse(
                new PlanRequest(p.startDate(), p.targetDate(), Arrays.stream(p.days()).boxed().toList(), p.highMinutes(),
                        p.mediumMinutes(), p.lowMinutes(), p.reviewMinutes(),
                        all.stream().filter(t -> !t.inPlan()).map(TopicRow::id).collect(Collectors.toSet())),
                (int) inPlan.stream().filter(TopicRow::finished).count(), inPlan.size(),
                forecast(p, in, r), in.detailUntil(),
                r.weeks().stream().filter(w -> w.start().isAfter(in.detailUntil())).limit(NEXT_WEEKS)
                        .map(w -> new WeekResponse(w.start(), w.minutes(), w.reviews(), w.newTopicIds().stream().map(byId::get)
                                .map(t -> new TopicRef(t.id(), t.name(), t.subjectName(), t.subjectColor())).toList()))
                        .toList(),
                inPlan.stream().filter(t -> !t.finished() && need(p, t) - t.studied() < PlanEngine.MIN_BLOCK)
                        .map(t -> new ConfirmTopic(t.id(), t.name(), t.subjectName(), t.subjectColor(), t.studied())).toList());
    }

    private static Forecast forecast(StudyPlan p, Input in, Result r) {
        boolean onTime = r.finish() != null && !r.finish().isAfter(p.targetDate());
        return new Forecast(r.finish(), onTime, p.weeklyMinutes(), onTime ? null : PlanEngine.requiredWeeklyMinutes(in, p.targetDate()));
    }

    private static StudyPlan toPlan(PlanRequest r, LocalDate today) {
        if (!r.targetDate().isAfter(r.startDate())) throw new BusinessRuleException("Bitiş tarihi başlangıçtan sonra olmalı.");
        if (!r.targetDate().isAfter(today)) throw new BusinessRuleException("Bitiş tarihi bugünden sonra olmalı.");
        if (r.startDate().isAfter(today.plusYears(1)) || r.targetDate().isAfter(today.plusYears(5))) {
            throw new BusinessRuleException("Plan en geç bir yıl içinde başlamalı ve 5 yıl içinde bitmeli.");
        }
        if (r.dayMinutes().stream().anyMatch(m -> m > 0 && m < PlanEngine.MIN_BLOCK)) {
            throw new BusinessRuleException("Çalışacağın bir gün en az " + PlanEngine.MIN_BLOCK + " dakika olmalı. Boş günler için 0 yaz.");
        }
        if (r.dayMinutes().stream().allMatch(m -> m == 0)) throw new BusinessRuleException("En az bir güne çalışma süresi yazmalısın.");
        return new StudyPlan(r.startDate(), r.targetDate(), StudyPlan.join(r.dayMinutes()), r.highMinutes(), r.mediumMinutes(),
                r.lowMinutes(), r.reviewMinutes());
    }
}
