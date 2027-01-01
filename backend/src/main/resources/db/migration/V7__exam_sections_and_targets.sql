-- =====================================================================
-- V7: Dersin sınav bölümü (Genel Yetenek / Genel Kültür) ve bölüm bazında hedef net
-- Yalnızca boş bırakılabilen yeni sütunlar eklenir; mevcut kayıtlar silinmez, adları ve süreleri değişmez.
-- =====================================================================

ALTER TABLE subject ADD COLUMN section VARCHAR(2) CHECK (section IN ('GY', 'GK'));

-- Hedefi kullanıcı girer; boşsa hedef gösterilmez (uydurulmaz).
ALTER TABLE user_settings
    ADD COLUMN target_net_gy NUMERIC(5, 2) CHECK (target_net_gy BETWEEN 0 AND 200),
    ADD COLUMN target_net_gk NUMERIC(5, 2) CHECK (target_net_gk BETWEEN 0 AND 200);

-- Adından anlaşılan dersler bölümüne yerleştirilir; kalanları kullanıcı "Dersi düzenle"den seçer.
UPDATE subject SET section = 'GY'
WHERE name LIKE ANY (ARRAY['%Türkçe%', '%TÜRKÇE%', '%türkçe%', '%Matematik%', '%MATEMATİK%', '%matematik%',
                           '%Geometri%', '%GEOMETRİ%', '%geometri%']);
UPDATE subject SET section = 'GK'
WHERE section IS NULL
  AND name LIKE ANY (ARRAY['%Tarih%', '%TARİH%', '%tarih%', '%Coğrafya%', '%COĞRAFYA%', '%coğrafya%',
                           '%Vatandaşlık%', '%VATANDAŞLIK%', '%vatandaşlık%', '%Anayasa%', '%Güncel%', '%GÜNCEL%', '%güncel%']);
