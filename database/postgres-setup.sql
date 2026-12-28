-- Run once:  psql -U postgres -f database/postgres-setup.sql
-- Tables are created automatically by the backend on first start (hibernate ddl-auto: update).
SELECT 'CREATE DATABASE smartdesk' WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'smartdesk')\gexec
