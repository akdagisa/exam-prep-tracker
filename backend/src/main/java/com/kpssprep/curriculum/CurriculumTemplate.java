package com.kpssprep.curriculum;

import com.kpssprep.subject.ExamSection;
import com.kpssprep.subject.Priority;

import java.util.List;

/** resources/templates/*.json dosyasının karşılığı: bir sınavın ders ve konu şablonu. */
public record CurriculumTemplate(String id, String title, String note, String checkedOn, List<String> sources,
                                 List<SubjectTemplate> subjects) {

    public record SubjectTemplate(String name, ExamSection section, String color, List<String> aliases, String questions,
                                  List<TopicTemplate> topics) {}

    public record TopicTemplate(String name, Priority priority) {}
}
