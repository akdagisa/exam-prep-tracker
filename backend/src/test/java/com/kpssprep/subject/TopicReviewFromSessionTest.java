package com.kpssprep.subject;

import com.kpssprep.common.CurrentUserProvider;
import com.kpssprep.settings.SettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TopicReviewFromSessionTest {

    /** İstanbul'da 2 Ocak 00:30: UTC'de hâlâ 1 Ocak. */
    private static final Instant ENDED = Instant.parse("2027-01-01T21:30:00Z");

    @Mock TopicRepository repository;
    @Mock TopicReviewRepository reviews;
    @Mock SubjectLookup lookup;
    @Mock SettingsService settings;

    TopicService service;
    Topic topic;

    @BeforeEach
    void setUp() {
        service = new TopicService(repository, reviews, lookup, new CurrentUserProvider(), settings, Clock.fixed(ENDED, ZoneOffset.UTC));
        topic = new Topic();
        topic.setSubject(new Subject());
        when(lookup.requireTopic(9L)).thenReturn(topic);
        when(settings.zone()).thenReturn(ZoneId.of("Europe/Istanbul"));
    }

    @Test
    void usesLocalDayAndPlansNextReview() {
        when(settings.today()).thenReturn(LocalDate.of(2027, 1, 2));
        service.reviewFromSession(9L, 5, ENDED);
        assertThat(topic.getLastReviewedOn()).isEqualTo(LocalDate.of(2027, 1, 2));
        assertThat(topic.getNextReviewOn()).isEqualTo(LocalDate.of(2027, 1, 9)); // aşama 1: 7 gün
        verify(reviews).save(any());
    }

    @Test
    void sameDayIsNotCountedTwice() {
        topic.setLastReviewedOn(LocalDate.of(2027, 1, 2));
        topic.setNextReviewOn(LocalDate.of(2027, 1, 9));
        service.reviewFromSession(9L, 2, ENDED);
        assertThat(topic.getNextReviewOn()).isEqualTo(LocalDate.of(2027, 1, 9));
        verify(reviews, never()).save(any());
    }
}
