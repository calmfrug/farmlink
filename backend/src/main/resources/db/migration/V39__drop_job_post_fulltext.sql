ALTER TABLE job_post
    DROP INDEX ft_job_post_all,
    DROP INDEX ft_job_post_title,
    DROP INDEX ft_job_post_content,
    FORCE;
