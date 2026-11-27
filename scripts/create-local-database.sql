-- For developers who use a MySQL 8 installed on their machine instead of Docker.
-- Run once as an administrator, for example:
--   mysql -u root -p < scripts/create-local-database.sql
-- It creates the same database and login that docker-compose.yml provides.
-- These credentials are for local development only.

CREATE DATABASE IF NOT EXISTS barabar
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_0900_ai_ci;

CREATE USER IF NOT EXISTS 'barabar'@'localhost' IDENTIFIED BY 'barabar';
GRANT ALL PRIVILEGES ON barabar.* TO 'barabar'@'localhost';
FLUSH PRIVILEGES;
