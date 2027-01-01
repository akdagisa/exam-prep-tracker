package com.kpssprep.plan;

import com.kpssprep.common.StudyType;
import com.kpssprep.subject.Priority;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Planın okuyup yazdığı tablolar. Her sorgu kullanıcıya göre filtrelidir. */
@Repository
class PlanStore {

    /** Planın serbestçe değiştirebileceği görev: kendisi eklemiş, yapılmamış ve hiç çalışma kaydı bağlanmamış. */
    private static final String REPLACEABLE = """
            k.auto_planned and k.status = 'PLANNED' and not exists (select 1 from study_session x where x.task_id = k.id)""";

    /** Görevin gününde o konuya ait tamamlanmış çalışma var mı? (Göreve bağlanmamış olsa da sayılır.) */
    private static final String WORKED = """
            exists (select 1 from study_session x where x.status = 'COMPLETED' and (x.task_id = k.id
                or (x.user_id = k.user_id and x.topic_id = k.topic_id and (x.started_at at time zone :tz)::date = k.task_date)))""";

    /** studied: çalışılan dakika + kayıtsız "yapıldı" görevleri + kullanıcının ileriye koyduğu görevler. */
    record TopicRow(long id, String name, long subjectId, String subjectName, String subjectColor, String status,
                    Priority priority, Integer estimatedMinutes, LocalDate nextReviewOn, int reviewStage, boolean inPlan,
                    int studied, int reserved, boolean reviewReserved) {

        boolean finished() { return "COMPLETED".equals(status) || "NEEDS_REVISION".equals(status); }
    }

    record TaskRow(long id, LocalDate date, long topicId, String topicName, StudyType type, int minutes) {
    }

    private final JdbcClient jdbc;

    PlanStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Satırı kilitler: iki sekme aynı anda yenilemeye kalkarsa ikincisi bekler, görevler çiftlenmez. */
    Optional<StudyPlan> lock(long user) {
        return jdbc.sql("select * from study_plan where user_id = :u for update").param("u", user).query(StudyPlan.class).optional();
    }

    Optional<StudyPlan> find(long user) {
        return jdbc.sql("select * from study_plan where user_id = :u").param("u", user).query(StudyPlan.class).optional();
    }

    void save(long user, StudyPlan p) {
        jdbc.sql("""
                insert into study_plan (user_id, start_date, target_date, day_minutes, high_minutes, medium_minutes, low_minutes, review_minutes)
                values (:u, :sd, :td, :dm, :hi, :me, :lo, :rv)
                on conflict (user_id) do update set start_date = :sd, target_date = :td, day_minutes = :dm, high_minutes = :hi,
                    medium_minutes = :me, low_minutes = :lo, review_minutes = :rv, updated_at = now()
                """).param("u", user).param("sd", p.startDate()).param("td", p.targetDate()).param("dm", p.dayMinutes())
                .param("hi", p.highMinutes()).param("me", p.mediumMinutes()).param("lo", p.lowMinutes()).param("rv", p.reviewMinutes())
                .update();
    }

    void delete(long user) {
        jdbc.sql("delete from study_plan where user_id = :u").param("u", user).update();
    }

    void setExcluded(long user, Set<Long> excluded) {
        jdbc.sql("""
                update topic t set in_plan = not (t.id = any(:ex)) from subject s where s.id = t.subject_id and s.user_id = :u
                """).param("ex", excluded.toArray(Long[]::new)).param("u", user).update();
    }

    List<TopicRow> topics(long user, LocalDate today, ZoneId zone) {
        return jdbc.sql("""
                select t.id, t.name, s.id as subject_id, s.name as subject_name, s.color as subject_color, t.status, t.priority,
                       t.estimated_minutes, t.next_review_on, t.review_stage, t.in_plan,
                       coalesce((select sum(x.duration_minutes) from study_session x where x.topic_id = t.id and x.status = 'COMPLETED'
                                   and x.study_type in ('LEARNING', 'PRACTICE')), 0)
                     + coalesce((select sum(k.planned_minutes) from study_task k where k.topic_id = t.id and k.status = 'DONE'
                                   and k.study_type in ('LEARNING', 'PRACTICE')
                                   and not (%2$s)), 0) as studied,
                       coalesce((select sum(k.planned_minutes) from study_task k where k.topic_id = t.id and k.status = 'PLANNED'
                                   and k.task_date >= :today and k.study_type in ('LEARNING', 'PRACTICE')
                                   and not exists (select 1 from study_session x where x.task_id = k.id)
                                   and not (%1$s)), 0) as reserved,
                       exists (select 1 from study_task k where k.topic_id = t.id and k.status = 'PLANNED' and k.task_date >= :today
                                   and k.study_type = 'REVIEW' and not (%1$s)) as review_reserved
                from topic t join subject s on s.id = t.subject_id
                where s.user_id = :u
                order by s.sort_order, s.name, t.sort_order, t.id
                """.formatted(REPLACEABLE, WORKED)).param("u", user).param("today", today).param("tz", zone.getId()).query(TopicRow.class).list();
    }

    /** Bugünden itibaren planın dokunamayacağı görevlerin gün başına dakikası (yapılan ve atlananlar dahil). */
    Map<LocalDate, Integer> occupied(long user, LocalDate today) {
        Map<LocalDate, Integer> map = new HashMap<>();
        jdbc.sql("""
                select k.task_date, sum(k.planned_minutes) as total from study_task k
                where k.user_id = :u and k.task_date >= :today and not (%s) group by k.task_date
                """.formatted(REPLACEABLE)).param("u", user).param("today", today)
                .query(rs -> { map.put(rs.getObject("task_date", LocalDate.class), rs.getInt("total")); });
        return map;
    }

    /** Planın değiştirebileceği görevler, tarihe göre. */
    List<TaskRow> replaceable(long user, LocalDate from, LocalDate to) {
        return jdbc.sql("""
                select k.id, k.task_date as date, k.topic_id, t.name as topic_name, k.study_type as type, k.planned_minutes as minutes
                from study_task k join topic t on t.id = k.topic_id
                where k.user_id = :u and k.task_date between :from and :to and %s order by k.task_date, k.id
                """.formatted(REPLACEABLE)).param("u", user).param("from", from).param("to", to).query(TaskRow.class).list();
    }

    /** Konu bu arada silinmişse hiçbir şey eklenmez. */
    Optional<Long> insert(long user, PlanEngine.Block b) {
        return jdbc.sql("""
                insert into study_task (user_id, subject_id, topic_id, task_date, planned_minutes, study_type, status, auto_planned)
                select s.user_id, s.id, t.id, :d, :m, :type, 'PLANNED', true
                from topic t join subject s on s.id = t.subject_id where t.id = :t and s.user_id = :u
                returning id
                """).param("d", b.date()).param("m", b.minutes()).param("type", b.type().name()).param("t", b.topicId()).param("u", user)
                .query(Long.class).optional();
    }

    void deleteTasks(long user, Collection<Long> ids) {
        if (ids.isEmpty()) return;
        jdbc.sql("delete from study_task k where k.user_id = :u and k.id in (:ids) and " + REPLACEABLE)
                .paramSource(new MapSqlParameterSource("u", user).addValue("ids", ids)).update();
    }

    /** Günü geçmiş ama o gün konusu çalışılmış plan görevleri yapıldı sayılır. */
    List<Long> markWorkedAsDone(long user, LocalDate today, ZoneId zone) {
        return jdbc.sql("""
                update study_task k set status = 'DONE', updated_at = now()
                where k.user_id = :u and k.auto_planned and k.status = 'PLANNED' and k.task_date < :today and %s returning k.id
                """.formatted(WORKED)).param("u", user).param("today", today).param("tz", zone.getId()).query(Long.class).list();
    }

    void setStatus(long user, Collection<Long> ids, String from, String to) {
        if (ids.isEmpty()) return;
        jdbc.sql("""
                update study_task set status = :to, updated_at = now()
                where user_id = :u and id in (:ids) and auto_planned and status = :from
                """).param("to", to).param("u", user).param("ids", ids).param("from", from).update();
    }

    void markRenewed(long user, LocalDate today, String change) {
        jdbc.sql("update study_plan set renewed_on = :d, last_change = :c where user_id = :u")
                .param("d", today).param("c", change).param("u", user).update();
    }

    void pause(long user, LocalDate today) {
        jdbc.sql("update study_plan set paused_on = :d, last_change = null where user_id = :u").param("d", today).param("u", user).update();
    }

    void resume(long user, LocalDate today) {
        jdbc.sql("update study_plan set paused_on = null, resumed_on = :d where user_id = :u").param("d", today).param("u", user).update();
    }

    /** Son 3 denemede eksik işaretlenen konular: son işaretten beri çözülen ve kullanıcının plana koyduğu soru çözümü dakikası. */
    Map<Long, Integer> practiceSinceWeak(long user, LocalDate today, ZoneId zone) {
        Map<Long, Integer> map = new HashMap<>();
        jdbc.sql("""
                with weak as (
                    select w.topic_id, max(e.exam_date) as since from mock_exam_weak_topic w
                    join (select id, exam_date from mock_exam where user_id = :u order by exam_date desc, id desc limit 3) e on e.id = w.mock_exam_id
                    group by w.topic_id)
                select weak.topic_id,
                       coalesce((select sum(x.duration_minutes) from study_session x where x.topic_id = weak.topic_id and x.status = 'COMPLETED'
                                   and x.study_type = 'PRACTICE' and (x.started_at at time zone :tz)::date > weak.since), 0)
                     + coalesce((select sum(k.planned_minutes) from study_task k where k.topic_id = weak.topic_id and k.study_type = 'PRACTICE'
                                   and ((k.status = 'DONE' and k.task_date > weak.since and not (%2$s))
                                     or (k.status = 'PLANNED' and k.task_date >= :today and not (%1$s)))), 0) as practiced
                from weak
                """.formatted(REPLACEABLE, WORKED)).param("u", user).param("today", today).param("tz", zone.getId())
                .query(rs -> { map.put(rs.getLong("topic_id"), rs.getInt("practiced")); });
        return map;
    }

    /** İki tarih arasında (dahil) konu, soru ve tekrar çalışılan dakika. */
    int workedMinutes(long user, LocalDate from, LocalDate to, ZoneId zone) {
        return jdbc.sql("""
                select coalesce((select sum(x.duration_minutes) from study_session x where x.user_id = :u and x.status = 'COMPLETED'
                                   and x.study_type in ('LEARNING', 'PRACTICE', 'REVIEW')
                                   and (x.started_at at time zone :tz)::date between :from and :to), 0)
                     + coalesce((select sum(k.planned_minutes) from study_task k where k.user_id = :u and k.status = 'DONE'
                                   and k.study_type in ('LEARNING', 'PRACTICE', 'REVIEW') and k.task_date between :from and :to
                                   and not (%s)), 0)
                """.formatted(WORKED)).param("u", user).param("from", from).param("to", to).param("tz", zone.getId())
                .query(Integer.class).single();
    }
}
