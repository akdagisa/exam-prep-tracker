package com.kpssprep.analysis;

import java.time.LocalDate;
import java.util.List;

public final class AnalysisDtos {

    private AnalysisDtos() {
    }

    public record ReasonResponse(String code, String text, int weight) {
    }

    public record Recommendation(
            Long topicId, String topicName, Long subjectId, String subjectName, String subjectColor,
            String status, int score, String summary, List<ReasonResponse> reasons, List<String> dataNotes
    ) {
    }

    /** Çalışma verisi gerektirmeyen "sırada ne var" önerisi. */
    public record NextTopic(Long topicId, String topicName, Long subjectId, String subjectName, String subjectColor,
                            String status, String reason) {
    }

    public record WeakTopicReport(
            LocalDate generatedFor,
            int examsConsidered,
            int topicsAnalyzed,
            List<Recommendation> recommendations,
            /** Kullanıcıya gösterilecek genel uyarılar (ör. hiç deneme yok). */
            List<String> limitations,
            List<NextTopic> nextTopics
    ) {
    }
}
