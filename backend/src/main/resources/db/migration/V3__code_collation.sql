ALTER TABLE common_code DROP FOREIGN KEY fk_common_code_group;
ALTER TABLE member DROP FOREIGN KEY fk_member_grade_code;

ALTER TABLE common_code_group
    MODIFY group_code VARCHAR(20) COLLATE utf8mb4_0900_as_cs NOT NULL;

ALTER TABLE common_code
    MODIFY group_code VARCHAR(20) COLLATE utf8mb4_0900_as_cs NOT NULL,
    MODIFY code       VARCHAR(20) COLLATE utf8mb4_0900_as_cs NOT NULL;

ALTER TABLE grade_policy
    MODIFY grade_code VARCHAR(10) COLLATE utf8mb4_0900_as_cs NOT NULL;

ALTER TABLE member
    MODIFY region_code VARCHAR(20) COLLATE utf8mb4_0900_as_cs NULL,
    MODIFY grade_code  VARCHAR(10) COLLATE utf8mb4_0900_as_cs NULL;

ALTER TABLE grade_history
    MODIFY before_grade VARCHAR(10) COLLATE utf8mb4_0900_as_cs NULL,
    MODIFY after_grade  VARCHAR(10) COLLATE utf8mb4_0900_as_cs NOT NULL;

ALTER TABLE common_code
    ADD CONSTRAINT fk_common_code_group FOREIGN KEY (group_code) REFERENCES common_code_group (group_code);
ALTER TABLE member
    ADD CONSTRAINT fk_member_grade_code FOREIGN KEY (grade_code) REFERENCES grade_policy (grade_code);
