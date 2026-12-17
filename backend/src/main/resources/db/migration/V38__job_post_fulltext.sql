CREATE FULLTEXT INDEX ft_job_post_all ON job_post (title, description, work_detail) WITH PARSER ngram;
CREATE FULLTEXT INDEX ft_job_post_title ON job_post (title) WITH PARSER ngram;
CREATE FULLTEXT INDEX ft_job_post_content ON job_post (description, work_detail) WITH PARSER ngram;
