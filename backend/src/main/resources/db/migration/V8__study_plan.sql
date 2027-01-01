-- =====================================================================
-- V8: Kendini yenileyen çalışma planı
-- Yeni bir tablo ve varsayılan değeri olan iki sütun eklenir; mevcut görevler ve konular değişmez.
-- =====================================================================

CREATE TABLE study_plan (
    user_id        BIGINT       PRIMARY KEY REFERENCES app_user (id) ON DELETE CASCADE,
    start_date     DATE         NOT NULL,
    target_date    DATE         NOT NULL,   -- kullanıcı girer; resmî sınav tarihi değildir
    day_minutes    VARCHAR(40)  NOT NULL,   -- pazartesiden pazara dakika: '90,0,80,0,80,110,0'
    high_minutes   INT          NOT NULL DEFAULT 240 CHECK (high_minutes BETWEEN 30 AND 6000),
    medium_minutes INT          NOT NULL DEFAULT 150 CHECK (medium_minutes BETWEEN 30 AND 6000),
    low_minutes    INT          NOT NULL DEFAULT 90  CHECK (low_minutes BETWEEN 30 AND 6000),
    review_minutes INT          NOT NULL DEFAULT 30  CHECK (review_minutes BETWEEN 15 AND 120),
    paused_on      DATE,                    -- dolu ise plan duraklatılmıştır
    resumed_on     DATE,                    -- son devam tarihi: ara, tempo hesabına girmez
    renewed_on     DATE,                    -- son yenilemenin günü: günde en fazla bir kez kendiliğinden yenilenir
    last_change    TEXT,                    -- son yenilemenin özeti ve geri alma bilgisi (JSON)
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_plan_dates CHECK (target_date > start_date)
);

-- Konu plana girsin mi? Kullanıcı kapatırsa konu silinmez, yalnızca plan dışı kalır.
ALTER TABLE topic ADD COLUMN in_plan BOOLEAN NOT NULL DEFAULT true;

-- Planın eklediği görevler. Kullanıcı düzenleyince ya da taşıyınca false olur ve plan ona bir daha dokunmaz.
ALTER TABLE study_task ADD COLUMN auto_planned BOOLEAN NOT NULL DEFAULT false;
