package com.kpssprep;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Gerçek PostgreSQL (Testcontainers) + gerçek Flyway migration + tam Spring context.
 * Docker yoksa bu sınıf atlanır (disabledWithoutDocker), unit testler yine çalışır.
 * Zaman sabit: 2026-12-18 12:00 UTC (Cuma, İstanbul 15:00).
 */
@SpringBootTest(properties = "app.backup.enabled=false")
@AutoConfigureMockMvc
@WithMockUser // giriş yapılmış sayılır; girişin kendisi AuthIntegrationTest'te
@Testcontainers(disabledWithoutDocker = true)
class ApiIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    static final Instant NOW = Instant.parse("2026-12-18T12:00:00Z");

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private ResultActions postJson(String url, String body) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions putJson(String url, String body) throws Exception {
        return mvc.perform(put(url).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private long idOf(ResultActions result) throws Exception {
        JsonNode node = json.readTree(result.andReturn().getResponse().getContentAsString());
        return node.get("id").asLong();
    }

    @Test
    void sessionFlow_idempotentAndOverlapSafe_andDashboardCountsOnce() throws Exception {
        long subjectId = idOf(postJson("/api/subjects", """
                {"name":"Matematik","color":"#ef4444"}""").andExpect(status().isCreated()));
        long topicId = idOf(postJson("/api/subjects/" + subjectId + "/topics", """
                {"name":"Problemler","priority":"HIGH"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("NOT_STARTED")));

        UUID requestId = UUID.randomUUID();
        String session = """
                {"clientRequestId":"%s","topicId":%d,
                 "startedAt":"2026-12-18T08:00:00Z","endedAt":"2026-12-18T09:30:00Z",
                 "breakMinutes":10,"studyType":"PRACTICE",
                 "correctCount":20,"wrongCount":5,"blankCount":0}""".formatted(requestId, topicId);

        long sessionId = idOf(postJson("/api/sessions", session)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.durationMinutes").value(80))   // 90 - 10 mola (DB generated column)
                .andExpect(jsonPath("$.subjectId").value(subjectId))  // konudan çözümlendi
                .andExpect(jsonPath("$.questionsSolved").value(25)));

        // Aynı istek tekrar: yeni kayıt yok, aynı kayıt 200 ile döner.
        postJson("/api/sessions", session)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(sessionId));

        // Çakışan zaman aralığı: 409.
        postJson("/api/sessions", """
                {"clientRequestId":"%s","startedAt":"2026-12-18T09:00:00Z","endedAt":"2026-12-18T10:00:00Z",
                 "studyType":"REVIEW"}""".formatted(UUID.randomUUID()))
                .andExpect(status().isConflict());

        mvc.perform(get("/api/topics/" + topicId))
                .andExpect(jsonPath("$.actualMinutes").value(80))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS")); // ilk çalışmada otomatik

        mvc.perform(get("/api/dashboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.targetExamYear").value(2028))
                .andExpect(jsonPath("$.thisWeekMinutes").value(80))
                .andExpect(jsonPath("$.totalMinutes").value(80))
                .andExpect(jsonPath("$.questionsThisWeek").value(25))
                .andExpect(jsonPath("$.goalPercent").value(22))       // 80 / 360
                .andExpect(jsonPath("$.thisWeekDaily.length()").value(7))
                .andExpect(jsonPath("$.weeklyTrend.length()").value(8));
    }

    @Test
    void dailyQuote_seededByMigration_userQuotesValidated_builtinsProtected() throws Exception {
        mvc.perform(get("/api/quotes/today"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quote.text").isNotEmpty())
                .andExpect(jsonPath("$.quote.source").isNotEmpty());

        String text = "Test sözü " + UUID.randomUUID();
        String body = """
                {"category":"SOZ","text":"%s","source":"Test"}""".formatted(text);
        postJson("/api/quotes", body).andExpect(status().isCreated()).andExpect(jsonPath("$.builtin").value(false));
        postJson("/api/quotes", body).andExpect(status().isConflict());
        postJson("/api/quotes", """
                {"category":"SOZ","text":"  ","source":""}""").andExpect(status().isBadRequest());

        // Numara sabit varsayılmaz: yedekten geri yükleme sözlere yeni numara verir.
        Long builtinId = null;
        for (JsonNode q : json.readTree(mvc.perform(get("/api/quotes")).andReturn().getResponse().getContentAsString())) {
            if (q.get("builtin").asBoolean()) builtinId = q.get("id").asLong();
        }
        assertThat(builtinId).isNotNull();
        mvc.perform(delete("/api/quotes/" + builtinId)).andExpect(status().isBadRequest());   // hazır söz silinmez
    }

    @Test
    void timer_onlyOneRunning_andTooShortIsRejected() throws Exception {
        long id = idOf(postJson("/api/sessions/timer/start", """
                {"clientRequestId":"%s","studyType":"LEARNING"}""".formatted(UUID.randomUUID()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("RUNNING")));

        postJson("/api/sessions/timer/start", """
                {"clientRequestId":"%s","studyType":"LEARNING"}""".formatted(UUID.randomUUID()))
                .andExpect(status().isConflict());

        mvc.perform(get("/api/sessions/timer/active")).andExpect(jsonPath("$.id").value(id));

        // Saat sabit olduğundan süre 0 -> 1 dakikadan kısa.
        postJson("/api/sessions/" + id + "/stop", "{}").andExpect(status().isBadRequest());

        mvc.perform(delete("/api/sessions/" + id)).andExpect(status().isNoContent());
        mvc.perform(get("/api/sessions/timer/active")).andExpect(status().isNoContent());
    }

    @Test
    void mockExam_netUsesSnapshotOfRule() throws Exception {
        long typeId = idOf(postJson("/api/exam-types", """
                {"name":"Test Kuralı","wrongsPerCorrect":4}""").andExpect(status().isCreated()));
        long subjectId = idOf(postJson("/api/subjects", """
                {"name":"Türkçe"}""").andExpect(status().isCreated()));

        long examId = idOf(postJson("/api/mock-exams", """
                {"name":"Deneme 1","examDate":"2026-12-15","examTypeId":%d,
                 "results":[{"subjectId":%d,"correctCount":30,"wrongCount":8,"blankCount":2}]}"""
                .formatted(typeId, subjectId))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalNet").value(28.0))
                .andExpect(jsonPath("$.results[0].net").value(28.0)));

        // Kural değişir: eski denemenin neti DEĞİŞMEMELİ.
        putJson("/api/exam-types/" + typeId, """
                {"name":"Test Kuralı","wrongsPerCorrect":2}""").andExpect(status().isOk());
        mvc.perform(get("/api/mock-exams/" + examId)).andExpect(jsonPath("$.totalNet").value(28.0));

        // Sonucu güncelle (aynı ders, yerinde güncelleme — unique kısıtı patlamamalı).
        putJson("/api/mock-exams/" + examId, """
                {"name":"Deneme 1","examDate":"2026-12-15","examTypeId":%d,
                 "results":[{"subjectId":%d,"correctCount":32,"wrongCount":4,"blankCount":4}]}"""
                .formatted(typeId, subjectId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalNet").value(31.0));

        // Denemede kullanılan ders silinemez.
        mvc.perform(delete("/api/subjects/" + subjectId)).andExpect(status().isConflict());
        // Kullanılan sınav türü silinemez.
        mvc.perform(delete("/api/exam-types/" + typeId)).andExpect(status().isConflict());
    }

    @Test
    void validationErrorsAreReadable() throws Exception {
        postJson("/api/subjects", """
                {"name":"","color":"kırmızı"}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.name").exists())
                .andExpect(jsonPath("$.errors.color").exists());

        postJson("/api/subjects", """
                {"name":"Tarih"}""").andExpect(status().isCreated());
        postJson("/api/subjects", """
                {"name":"tarih"}""").andExpect(status().isConflict()); // büyük/küçük harf duyarsız
    }

    @Test
    void tasks_carryOverKeepsHistory() throws Exception {
        long taskId = idOf(postJson("/api/tasks", """
                {"taskDate":"2026-12-18","startTime":"20:00","endTime":"21:30","studyType":"REVIEW"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.plannedMinutes").value(90)));

        postJson("/api/tasks/" + taskId + "/carry-over", """
                {"targetDate":"2026-12-19"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.carriedFromTaskId").value(taskId))
                .andExpect(jsonPath("$.status").value("PLANNED"));

        mvc.perform(get("/api/tasks").param("from", "2026-12-18").param("to", "2026-12-19"))
                .andExpect(jsonPath("$[?(@.id == %d)].status".formatted(taskId)).value("CARRIED_OVER"));
    }

    @Test
    void sectionsTargetsAndReviewSession() throws Exception {
        long gy = idOf(postJson("/api/subjects", """
                {"name":"Bölüm Matematik","section":"GY"}""").andExpect(status().isCreated()).andExpect(jsonPath("$.section").value("GY")));
        long gk = idOf(postJson("/api/subjects", """
                {"name":"Bölüm Coğrafya","section":"GK"}""").andExpect(status().isCreated()));
        long typeId = idOf(postJson("/api/exam-types", """
                {"name":"Bölüm Testi","wrongsPerCorrect":4}""").andExpect(status().isCreated()));
        postJson("/api/mock-exams", """
                {"name":"Bölümlü","examDate":"2026-12-10","examTypeId":%d,
                 "results":[{"subjectId":%d,"correctCount":30,"wrongCount":8,"blankCount":2},
                            {"subjectId":%d,"correctCount":10,"wrongCount":4,"blankCount":0}]}""".formatted(typeId, gy, gk))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.gyNet").value(28.0)).andExpect(jsonPath("$.gkNet").value(9.0));

        putJson("/api/settings", """
                {"targetExamYear":2028,"weeklyGoalMinutes":360,"timezone":"Europe/Istanbul","targetNetGy":47,"targetNetGk":48.5}""")
                .andExpect(status().isOk()).andExpect(jsonPath("$.targetNetGk").value(48.5));

        long topicId = idOf(postJson("/api/subjects/" + gk + "/topics", """
                {"name":"İklim"}""").andExpect(status().isCreated()));
        mvc.perform(get("/api/analysis/weak-topics"))
                .andExpect(jsonPath("$.nextTopics[?(@.topicId == %d)]".formatted(topicId)).isNotEmpty());
        long sessionId = idOf(postJson("/api/sessions", """
                {"clientRequestId":"%s","topicId":%d,"startedAt":"2026-12-16T08:00:00Z","endedAt":"2026-12-16T09:00:00Z",
                 "studyType":"REVIEW","reviewQuality":5}""".formatted(UUID.randomUUID(), topicId)).andExpect(status().isCreated()));
        mvc.perform(get("/api/topics/" + topicId))
                .andExpect(jsonPath("$.lastReviewedOn").value("2026-12-16"))
                .andExpect(jsonPath("$.nextReviewOn").value("2026-12-23"));

        mvc.perform(delete("/api/sessions/" + sessionId)).andExpect(status().isNoContent()); // diğer testlerin toplam süresini bozmasın

        // Yedek: yeni alanlar gidiş-dönüşte korunur.
        String backup = mvc.perform(get("/api/export/backup")).andExpect(status().isOk())
                .andExpect(jsonPath("$.formatVersion").value(4)).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        postJson("/api/import/backup?confirm=REPLACE_ALL", backup).andExpect(status().isOk());
        mvc.perform(get("/api/settings")).andExpect(jsonPath("$.targetNetGy").value(47.0));
        mvc.perform(get("/api/subjects"))
                .andExpect(jsonPath("$[?(@.name == 'Bölüm Coğrafya')].section").value("GK"));
    }

    @Test
    void studyPlan_createsTwoWeeks_keepsOwnTasks_andRoundTripsInBackup() throws Exception {
        long subject = idOf(postJson("/api/subjects", """
                {"name":"Plan Dersi"}""").andExpect(status().isCreated()));
        long topic = idOf(postJson("/api/subjects/" + subject + "/topics", """
                {"name":"Plan Konusu","priority":"HIGH"}""").andExpect(status().isCreated()));
        long own = idOf(postJson("/api/tasks", """
                {"topicId":%d,"taskDate":"2027-02-01","plannedMinutes":60,"studyType":"LEARNING"}""".formatted(topic)).andExpect(status().isCreated()));
        mvc.perform(get("/api/plan")).andExpect(status().isNoContent());

        String plan = """
                {"startDate":"2027-02-01","targetDate":"2028-06-30","dayMinutes":[90,0,90,0,0,0,0],
                 "highMinutes":240,"mediumMinutes":150,"lowMinutes":90,"reviewMinutes":30,"excludedTopicIds":[]}""";
        postJson("/api/plan/preview", plan).andExpect(status().isOk()).andExpect(jsonPath("$.onTime").value(true));
        mvc.perform(get("/api/plan")).andExpect(status().isNoContent()); // önizleme kaydetmez
        putJson("/api/plan", plan).andExpect(status().isOk()).andExpect(jsonPath("$.detailUntil").value("2027-02-14"));
        putJson("/api/plan", plan.replace("[90,0,90", "[0,0,0")).andExpect(status().isBadRequest());

        mvc.perform(get("/api/tasks").param("from", "2027-02-01").param("to", "2027-03-31"))
                .andExpect(jsonPath("$[?(@.id == %d)].autoPlanned".formatted(own)).value(false))
                .andExpect(jsonPath("$[?(@.taskDate == '2027-02-01' && @.autoPlanned == true)].plannedMinutes").value(30)) // 90 - kendi 60'ı
                .andExpect(jsonPath("$[?(@.taskDate > '2027-02-14')]").isEmpty());

        String backup = mvc.perform(get("/api/export/backup")).andExpect(jsonPath("$.plan.dayMinutes").value("90,0,90,0,0,0,0"))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        postJson("/api/import/backup?confirm=REPLACE_ALL", backup).andExpect(status().isOk());
        mvc.perform(get("/api/plan")).andExpect(status().isOk()).andExpect(jsonPath("$.settings.targetDate").value("2028-06-30"));

        mvc.perform(delete("/api/plan")).andExpect(status().isNoContent());
        mvc.perform(get("/api/tasks").param("from", "2027-02-01").param("to", "2027-03-31"))
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].autoPlanned").value(false));
    }

    @Autowired
    org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Test
    void studyPlan_movesMissedDays_oncePerDay_andCanBeUndoneAndPaused() throws Exception {
        long subject = idOf(postJson("/api/subjects", """
                {"name":"Yenileme Dersi"}""").andExpect(status().isCreated()));
        postJson("/api/subjects/" + subject + "/topics", """
                {"name":"Yenileme Konusu"}""").andExpect(status().isCreated());
        putJson("/api/plan", """
                {"startDate":"2026-12-18","targetDate":"2028-06-30","dayMinutes":[60,60,60,60,60,60,60],
                 "highMinutes":240,"mediumMinutes":150,"lowMinutes":90,"reviewMinutes":30,"excludedTopicIds":[]}""")
                .andExpect(status().isOk());
        postJson("/api/plan/refresh", "{}").andExpect(jsonPath("$.changed").value(false)); // bugün zaten hesaplandı

        // Bir hafta geçmiş gibi. (Bugün diğer testlerin görevleriyle dolu olabilir; bu yüzden bir gün yetmez.)
        jdbc.update("update study_task set task_date = task_date - 7 where auto_planned");
        jdbc.update("update study_plan set renewed_on = renewed_on - 7");
        postJson("/api/plan/refresh", "{}").andExpect(jsonPath("$.changed").value(true));
        postJson("/api/plan/refresh", "{}").andExpect(jsonPath("$.changed").value(false));
        mvc.perform(get("/api/plan")).andExpect(jsonPath("$.change.canUndo").value(true)).andExpect(jsonPath("$.change.lines").isNotEmpty());
        assertThat(jdbc.queryForObject("select count(*) from study_task where auto_planned and status = 'CARRIED_OVER' and task_date < '2026-12-18'",
                Integer.class)).isPositive();

        postJson("/api/plan/undo", "{}").andExpect(status().isOk()).andExpect(jsonPath("$.change").isEmpty());
        assertThat(jdbc.queryForObject("select count(*) from study_task where auto_planned and status = 'CARRIED_OVER'", Integer.class)).isZero();
        postJson("/api/plan/undo", "{}").andExpect(status().isBadRequest());

        // Denemede eksik işaretlenen bitmiş konuya 60 dakika soru çözümü eklenir.
        long done = idOf(postJson("/api/subjects/" + subject + "/topics", """
                {"name":"Bitmiş Konu","status":"COMPLETED"}""").andExpect(status().isCreated()));
        long typeId = idOf(postJson("/api/exam-types", """
                {"name":"Plan Testi","wrongsPerCorrect":4}""").andExpect(status().isCreated()));
        postJson("/api/mock-exams", """
                {"name":"Eksikli deneme","examDate":"2026-12-18","examTypeId":%d,
                 "results":[{"subjectId":%d,"correctCount":5,"wrongCount":5,"blankCount":0}],"weakTopicIds":[%d]}"""
                .formatted(typeId, subject, done)).andExpect(status().isCreated());
        postJson("/api/plan/refresh?force=true", "{}").andExpect(jsonPath("$.changed").value(true));
        assertThat(jdbc.queryForObject("select sum(planned_minutes) from study_task where auto_planned and study_type = 'PRACTICE' and topic_id = " + done,
                Integer.class)).isEqualTo(60);

        postJson("/api/plan/pause", "{}").andExpect(jsonPath("$.pausedOn").value("2026-12-18"));
        assertThat(jdbc.queryForObject("select count(*) from study_task where auto_planned and status = 'PLANNED'", Integer.class)).isZero();
        postJson("/api/plan/refresh?force=true", "{}").andExpect(jsonPath("$.changed").value(false));
        postJson("/api/plan/resume", "{}").andExpect(jsonPath("$.pausedOn").isEmpty());
        assertThat(jdbc.queryForObject("select count(*) from study_task where auto_planned and status = 'PLANNED'", Integer.class)).isPositive();

        mvc.perform(delete("/api/plan")).andExpect(status().isNoContent());
        jdbc.update("delete from study_task where auto_planned"); // taşınmış kopyalar diğer testlere karışmasın
    }
}
