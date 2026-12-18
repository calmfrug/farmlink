DROP INDEX ft_job_post_all ON job_post;
DROP INDEX ft_job_post_title ON job_post;
DROP INDEX ft_job_post_content ON job_post;
ALTER TABLE job_post FORCE;
