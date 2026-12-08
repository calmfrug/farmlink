CREATE TABLE common_code_group (
    group_code VARCHAR(20) NOT NULL,
    group_name VARCHAR(50) NOT NULL,
    use_yn     CHAR(1)     NOT NULL DEFAULT 'Y',
    PRIMARY KEY (group_code)
);

CREATE TABLE common_code (
    group_code VARCHAR(20) NOT NULL,
    code       VARCHAR(20) NOT NULL,
    code_name  VARCHAR(50) NOT NULL,
    sort_order INT         NOT NULL,
    use_yn     CHAR(1)     NOT NULL DEFAULT 'Y',
    PRIMARY KEY (group_code, code),
    CONSTRAINT fk_common_code_group FOREIGN KEY (group_code) REFERENCES common_code_group (group_code)
);

INSERT INTO common_code_group (group_code, group_name) VALUES
    ('REGION', '지역'),
    ('CROP', '작물'),
    ('WORK_TYPE', '작업 종류'),
    ('REPORT_REASON', '신고 사유');

INSERT INTO common_code (group_code, code, code_name, sort_order) VALUES
    ('REGION', '11', '서울', 1),
    ('REGION', '26', '부산', 2),
    ('REGION', '27', '대구', 3),
    ('REGION', '28', '인천', 4),
    ('REGION', '29', '광주', 5),
    ('REGION', '30', '대전', 6),
    ('REGION', '31', '울산', 7),
    ('REGION', '36', '세종', 8),
    ('REGION', '41', '경기', 9),
    ('REGION', '51', '강원', 10),
    ('REGION', '43', '충북', 11),
    ('REGION', '44', '충남', 12),
    ('REGION', '52', '전북', 13),
    ('REGION', '46', '전남', 14),
    ('REGION', '47', '경북', 15),
    ('REGION', '48', '경남', 16),
    ('REGION', '50', '제주', 17);

INSERT INTO common_code (group_code, code, code_name, sort_order) VALUES
    ('CROP', 'APPLE', '사과', 1),
    ('CROP', 'PEAR', '배', 2),
    ('CROP', 'TANGERINE', '감귤', 3),
    ('CROP', 'STRAWBERRY', '딸기', 4),
    ('CROP', 'PEPPER', '고추', 5),
    ('CROP', 'CABBAGE', '배추', 6),
    ('CROP', 'GARLIC', '마늘', 7),
    ('CROP', 'ONION', '양파', 8),
    ('CROP', 'RICE', '벼', 9),
    ('CROP', 'ETC', '기타', 10);

INSERT INTO common_code (group_code, code, code_name, sort_order) VALUES
    ('WORK_TYPE', 'HARVEST', '수확', 1),
    ('WORK_TYPE', 'SOW_PLANT', '파종·정식', 2),
    ('WORK_TYPE', 'THINNING', '적과·순지르기', 3),
    ('WORK_TYPE', 'WEEDING', '제초', 4),
    ('WORK_TYPE', 'PACKING', '포장·선별', 5),
    ('WORK_TYPE', 'ETC', '기타', 6);

INSERT INTO common_code (group_code, code, code_name, sort_order) VALUES
    ('REPORT_REASON', 'NO_SHOW', '노쇼', 1),
    ('REPORT_REASON', 'UNPAID', '임금 미지급', 2),
    ('REPORT_REASON', 'ABUSE', '폭언', 3),
    ('REPORT_REASON', 'FAKE_POST', '허위 공고', 4),
    ('REPORT_REASON', 'ETC', '기타', 5);
