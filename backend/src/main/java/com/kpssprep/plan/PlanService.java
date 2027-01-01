package com.kpssprep.plan;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kpssprep.common.BusinessRuleException;
import com.kpssprep.common.CurrentUserProvider;
import com.kpssprep.common.NotFoundException;
import com.kpssprep.plan.PlanDtos.ChangeResponse;
import com.kpssprep.plan.PlanDtos.ConfirmTopic;
import com.kpssprep.plan.PlanDtos.Forecast;
import com.kpssprep.plan.PlanDtos.PlanRequest;
import com.kpssprep.plan.PlanDtos.PlanResponse;
import com.kpssprep.plan.PlanDtos.Tempo;
import com.kpssprep.plan.PlanDtos.TopicRef;
import com.kpssprep.plan.PlanDtos.WeekResponse;
import com.kpssprep.plan.PlanEngine.Block;
import com.kpssprep.plan.PlanEngine.Boost;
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
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Çalışma planı: konuları {@link PlanEngine} ile dağıtır, yalnızca önündeki iki haftayı göreve çevirir.
 * Kullanıcının kendi görevlerine, yapılmış işlere ve çalışma kayıtlarına hiç dokunmaz.
 */
@Service
public class PlanService {

    private static final int NEXT_WEEKS = 6;
    /** Denemede eksik çıkan bitmiş konuya ayrılan soru çözümü. */
    private static final int BOOST_MINUTES = 60;
    private static final int TEMPO_DAYS = 28;
    /** Bundan kısa geçmişten tempo çıkarmak yanıltır. */
    private static final int MIN_TEMPO_DAYS = 14;
    private static final LocalDate EVER = LocalDate.of(2000, 1, 1);
    private static final LocalDate FOREVER = LocalDate.of(9999, 1, 1);

    private final PlanStore store;
    private final SettingsService settings;
    private final CurrentUserProvider currentUser;

    private final ObjectMapper json;

    public PlanService(PlanStore store, SettingsService settings, CurrentUserProvider currentUser, ObjectMapper json) {
        this.json = json;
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
        StudyPlan saved = store.lock(user).orElseThrow();
        if (!saved.paused()) {
            renew(user, saved, today);
            store.markRenewed(user, today, null); // ayarı kullanıcı değiştirdi: özet ve geri alma gerekmez
        }
        return respond(user, store.find(user).orElseThrow(), today);
    }

    /**
     * Planı bugüne göre yeniler. Uygulama açılınca çağrılır; aynı gün ikinci kez çalışmaz (force hariç).
     * Satır kilidi sayesinde iki sekme aynı anda açılsa da görevler çiftlenmez.
     */
    @Transactional
    public boolean refresh(boolean force) {
        long user = currentUser.userId();
        LocalDate today = settings.today();
        StudyPlan p = store.lock(user).orElse(null);
        if (p == null || p.paused() || (!force && today.equals(p.renewedOn()))) return false;
        PlanChange change = renew(user, p, today);
        if (change.empty() && force && today.equals(p.renewedOn())) return false; // sabahki özet ve geri alma hakkı kalsın
        store.markRenewed(user, today, change.empty() ? null : write(change));
        return !change.empty();
    }

    /** Bugünkü yenilemeyi geri alır. Yarın plan yeniden hesaplanır. */
    @Transactional
    public PlanResponse undo() {
        long user = currentUser.userId();
        LocalDate today = settings.today();
        StudyPlan p = requireLocked(user);
        PlanChange c = read(p.lastChange());
        if (c == null || !c.date().equals(today)) throw new BusinessRuleException("Yalnızca bugünkü yenileme geri alınabilir.");
        store.deleteTasks(user, c.inserted());
        c.removed().forEach(t -> store.insert(user, new Block(t.date(), t.topicId(), 0, t.type(), t.minutes())));
        store.setStatus(user, c.missed(), "CARRIED_OVER", "PLANNED");
        store.setStatus(user, c.done(), "DONE", "PLANNED");
        store.markRenewed(user, today, null);
        return respond(user, store.find(user).orElseThrow(), today);
    }

    /** Ara verme: yapılmamış plan görevleri kalkar, dönünce plan o günden yeniden dağıtılır. */
    @Transactional
    public PlanResponse pause() {
        long user = currentUser.userId();
        LocalDate today = settings.today();
        if (!requireLocked(user).paused()) {
            store.markWorkedAsDone(user, today, settings.zone());
            store.setStatus(user, ids(store.replaceable(user, EVER, today.minusDays(1))), "PLANNED", "CARRIED_OVER");
            store.deleteTasks(user, ids(store.replaceable(user, today, FOREVER)));
            store.pause(user, today);
        }
        return respond(user, store.find(user).orElseThrow(), today);
    }

    @Transactional
    public PlanResponse resume() {
        long user = currentUser.userId();
        LocalDate today = settings.today();
        if (requireLocked(user).paused()) {
            store.resume(user, today);
            renew(user, store.find(user).orElseThrow(), today);
            store.markRenewed(user, today, null);
        }
        return respond(user, store.find(user).orElseThrow(), today);
    }

    /** Planı ve yapılmamış plan görevlerini kaldırır; yapılanlar ve kullanıcının görevleri kalır. */
    @Transactional
    public void delete() {
        long user = currentUser.userId();
        requireLocked(user);
        store.deleteTasks(user, ids(store.replaceable(user, EVER, FOREVER)));
        store.delete(user);
    }

    // ------------------------------------------------------------------ hesap

    /**
     * 1) Günü geçen görevler kapatılır: o gün çalışıldıysa yapıldı, çalışılmadıysa taşındı olur (süre konunun kalanına döner).
     * 2) Gelecekteki plan görevleri yeni hesaba eşitlenir; değişmeyen görevin satırı yerinde kalır.
     */
    private PlanChange renew(long user, StudyPlan p, LocalDate today) {
        List<Long> done = store.markWorkedAsDone(user, today, settings.zone());
        List<TaskRow> missed = store.replaceable(user, EVER, today.minusDays(1));
        store.setStatus(user, ids(missed), "PLANNED", "CARRIED_OVER");

        List<TaskRow> before = store.replaceable(user, today, FOREVER);
        List<Block> added = new ArrayList<>(PlanEngine.run(input(user, p, today, null)).blocks());
        List<TaskRow> removed = before.stream().filter(old -> !added.removeIf(b -> same(b, old))).toList();
        store.deleteTasks(user, ids(removed));
        List<Long> inserted = added.stream().map(b -> store.insert(user, b)).flatMap(Optional::stream).toList();

        Map<Long, TopicRow> topics = store.topics(user, today, settings.zone()).stream().collect(Collectors.toMap(TopicRow::id, Function.identity()));
        return new PlanChange(today, PlanSummary.lines(missed, before, removed, store.replaceable(user, today, FOREVER), topics, today),
                ids(missed), done, removed, inserted);
    }

    private StudyPlan requireLocked(long user) {
        return store.lock(user).orElseThrow(() -> new NotFoundException("Çalışma planı bulunamadı."));
    }

    private static List<Long> ids(List<TaskRow> tasks) {
        return tasks.stream().map(TaskRow::id).toList();
    }

    private String write(PlanChange c) {
        try {
            return json.writeValueAsString(c);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Okunamayan eski bir özet planı durdurmamalı: yok sayılır. */
    private PlanChange read(String text) {
        if (text == null) return null;
        try {
            return json.readValue(text, PlanChange.class);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private static boolean same(Block b, TaskRow t) {
        return b.date().equals(t.date()) && b.topicId() == t.topicId() && b.type() == t.type() && b.minutes() == t.minutes();
    }

    private Input input(long user, StudyPlan p, LocalDate today, Set<Long> excluded) {
        LocalDate from = p.startDate().isAfter(today) ? p.startDate() : today;
        List<Learn> learn = new ArrayList<>();
        List<Review> reviews = new ArrayList<>();
        List<Boost> boosts = new ArrayList<>();
        Map<Long, Integer> weak = store.practiceSinceWeak(user, today, settings.zone());
        Map<Long, Integer> finished = new HashMap<>();
        Map<Long, Integer> total = new HashMap<>();
        for (TopicRow t : store.topics(user, today, settings.zone())) {
            if (excluded == null ? !t.inPlan() : excluded.contains(t.id())) continue;
            total.merge(t.subjectId(), 1, Integer::sum);
            if (t.finished()) {
                finished.merge(t.subjectId(), 1, Integer::sum);
                if (t.nextReviewOn() != null && !t.reviewReserved()) {
                    reviews.add(new Review(t.id(), t.subjectId(), t.nextReviewOn(), t.reviewStage()));
                }
                if (weak.containsKey(t.id())) boosts.add(new Boost(t.id(), t.subjectId(), BOOST_MINUTES - weak.get(t.id())));
            } else {
                learn.add(new Learn(t.id(), t.subjectId(), need(p, t), t.studied() + t.reserved(), t.priority(),
                        "IN_PROGRESS".equals(t.status()), weak.containsKey(t.id())));
            }
        }
        return new Input(from, detailUntil(from), p.days(), p.reviewMinutes(), store.occupied(user, today), learn, reviews, boosts, finished, total);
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
        PlanChange change = read(p.lastChange());
        List<TopicRow> all = store.topics(user, today, settings.zone());
        List<TopicRow> inPlan = all.stream().filter(TopicRow::inPlan).toList();
        Map<Long, TopicRow> byId = all.stream().collect(Collectors.toMap(TopicRow::id, Function.identity()));
        Input in = input(user, p, today, null);
        Result r = PlanEngine.run(in);
        return new PlanResponse(
                new PlanRequest(p.startDate(), p.targetDate(), Arrays.stream(p.days()).boxed().toList(), p.highMinutes(),
                        p.mediumMinutes(), p.lowMinutes(), p.reviewMinutes(),
                        all.stream().filter(t -> !t.inPlan()).map(TopicRow::id).collect(Collectors.toSet())),
                (int) inPlan.stream().filter(TopicRow::finished).count(), inPlan.size(),
                forecast(p, in, r), tempo(user, p, in, today), in.detailUntil(),
                r.weeks().stream().filter(w -> w.start().isAfter(in.detailUntil())).limit(NEXT_WEEKS)
                        .map(w -> new WeekResponse(w.start(), w.minutes(), w.reviews(), w.newTopicIds().stream().map(byId::get)
                                .map(t -> new TopicRef(t.id(), t.name(), t.subjectName(), t.subjectColor())).toList()))
                        .toList(),
                inPlan.stream().filter(t -> !t.finished() && need(p, t) - t.studied() < PlanEngine.MIN_BLOCK)
                        .map(t -> new ConfirmTopic(t.id(), t.name(), t.subjectName(), t.subjectColor(), t.studied())).toList(),
                p.pausedOn(), change == null ? null : new ChangeResponse(change.date(), change.lines(), change.date().equals(today)));
    }

    private static Forecast forecast(StudyPlan p, Input in, Result r) {
        boolean onTime = r.finish() != null && !r.finish().isAfter(p.targetDate());
        return new Forecast(r.finish(), onTime, p.weeklyMinutes(), onTime ? null : PlanEngine.requiredWeeklyMinutes(in, p.targetDate()));
    }

    /** Gerçek tempo: plan en az iki haftadır sürüyorsa hesaplanır; verilen ara hesaba girmez. */
    private Tempo tempo(long user, StudyPlan p, Input in, LocalDate today) {
        if (p.paused()) return null;
        LocalDate from = Stream.of(p.startDate(), today.minusDays(TEMPO_DAYS), p.resumedOn()).filter(Objects::nonNull).max(LocalDate::compareTo).orElseThrow();
        if (from.plusDays(MIN_TEMPO_DAYS).isAfter(today)) return null;
        int planned = 0;
        for (LocalDate d = from; d.isBefore(today); d = d.plusDays(1)) planned += p.days()[d.getDayOfWeek().getValue() - 1];
        if (planned == 0) return null;
        int actual = store.workedMinutes(user, from, today.minusDays(1), settings.zone());
        int percent = (int) Math.round(actual * 100.0 / planned);
        LocalDate finish = PlanEngine.run(in.withDayMinutes(PlanEngine.scaled(p.days(), Math.min(percent, 200)))).finish();
        return new Tempo(percent, planned, actual, finish, finish != null && !finish.isAfter(p.targetDate()));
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
                r.lowMinutes(), r.reviewMinutes(), null, null, null, null);
    }
}
