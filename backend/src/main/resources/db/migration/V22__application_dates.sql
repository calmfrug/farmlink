ALTER TABLE job_post_date
    ADD COLUMN accepted_count INT NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_job_post_date_accepted_count CHECK (accepted_count >= 0);

CREATE TABLE job_application_date (
    application_id BIGINT NOT NULL,
    work_date      DATE   NOT NULL,
    PRIMARY KEY (application_id, work_date),
    CONSTRAINT fk_job_application_date_application FOREIGN KEY (application_id) REFERENCES job_application (id) ON DELETE RESTRICT
);

CREATE TABLE job_offer_date (
    offer_id  BIGINT NOT NULL,
    work_date DATE   NOT NULL,
    PRIMARY KEY (offer_id, work_date),
    CONSTRAINT fk_job_offer_date_offer FOREIGN KEY (offer_id) REFERENCES job_offer (id) ON DELETE CASCADE
);

INSERT INTO job_application_date (application_id, work_date)
SELECT a.id, d.work_date
FROM job_application a
JOIN job_post_date d ON d.job_post_id = a.job_post_id;

INSERT INTO job_offer_date (offer_id, work_date)
SELECT o.id, d.work_date
FROM job_offer o
JOIN job_post_date d ON d.job_post_id = o.job_post_id;

UPDATE job_post_date d
SET d.accepted_count = (
    SELECT COUNT(*) FROM job_application a
    WHERE a.job_post_id = d.job_post_id AND a.status IN ('ACCEPTED', 'COMPLETED', 'NO_SHOW'));

ALTER TABLE job_post DROP CHECK ck_job_post_accepted_count;

ALTER TABLE job_post DROP COLUMN accepted_count;

UPDATE daily_stat s
SET s.headcount_sum = COALESCE((
        SELECT SUM(j.headcount * (SELECT COUNT(*) FROM job_post_date d WHERE d.job_post_id = j.id))
        FROM job_post j
        WHERE j.first_work_date = s.stat_date AND j.region_code = s.region_code
          AND j.status IN ('OPEN', 'CLOSED', 'COMPLETED')), 0),
    s.accepted_count = COALESCE((
        SELECT SUM(d.accepted_count)
        FROM job_post j
        JOIN job_post_date d ON d.job_post_id = j.id
        WHERE j.first_work_date = s.stat_date AND j.region_code = s.region_code
          AND j.status IN ('OPEN', 'CLOSED', 'COMPLETED')), 0);
