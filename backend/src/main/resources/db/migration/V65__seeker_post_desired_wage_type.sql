ALTER TABLE seeker_post
    ADD COLUMN desired_wage_type VARCHAR(10) NOT NULL DEFAULT 'DAILY' AFTER desired_wage,
    DROP CHECK ck_seeker_post_desired_wage,
    ADD CONSTRAINT ck_seeker_post_desired_wage CHECK (
        (desired_wage_type = 'DAILY' AND desired_wage BETWEEN 10000 AND 1000000)
        OR (desired_wage_type = 'HOURLY' AND desired_wage BETWEEN 5000 AND 100000));
