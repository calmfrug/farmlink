ALTER TABLE report
    ADD COLUMN seeker_post_id BIGINT NULL AFTER application_id,
    ADD INDEX idx_report_seeker_post (seeker_post_id),
    ADD CONSTRAINT fk_report_seeker_post FOREIGN KEY (seeker_post_id) REFERENCES seeker_post (id) ON DELETE RESTRICT;

UPDATE common_code SET sort_order = 6 WHERE group_code = 'REPORT_REASON' AND code = 'ETC';

INSERT INTO common_code (group_code, code, code_name, sort_order)
VALUES ('REPORT_REASON', 'BAD_POST', '부적절한 글', 5);
