ALTER TABLE settlement
    ADD COLUMN hourly_wage INT NULL AFTER daily_wage,
    ADD COLUMN work_minutes INT NULL AFTER hourly_wage;
