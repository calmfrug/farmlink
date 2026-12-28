ALTER TABLE job_post
    ADD COLUMN has_street_number BOOLEAN GENERATED ALWAYS AS (
        REGEXP_LIKE(CONCAT_WS(' | ', title, work_detail, description),
            '(?:로|길|리|동|읍|면)\\s{0,2}(?:산\\s?)?\\d{1,5}(?:[-~]\\d{1,5}){0,3}(?:[가-힣]?길\\s?\\d{1,5}(?:[-~]\\d{1,5}){0,3})?(?:번지)?(?![0-9]|[-~:/.]\\d|,\\d{3}|[명인일달박시분개원만천회년월주평층톤팀조종차세줄대]|그루|박스|상자|킬로|키로|미터|%|(?i:kg|km|m))|\\d{1,5}(?:[-~]\\d{1,5}){0,3}번지')
    ) STORED NOT NULL AFTER description;
