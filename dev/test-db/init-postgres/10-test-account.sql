-- Runs once, on an empty data folder (the image runs the *.sql files of /docker-entrypoint-initdb.d with psql, as the superuser): the account and the database of
-- the database tests. CREATEROLE lets a test make and drop an account without CREATEDB; CREATEDB lets the test support copy a migrated template database for each test. The password is the public test value of ../test.pw,
-- which the build reads; the two must stay the same.
CREATE ROLE commons_test LOGIN CREATEDB CREATEROLE PASSWORD 'commons-test-not-a-secret';
CREATE DATABASE commons_test OWNER commons_test ENCODING 'UTF8';
REVOKE ALL ON DATABASE commons_test FROM PUBLIC;
-- The application account, with no right of its own: the test support grants it CONNECT on each copy it makes. Same public test password.
CREATE ROLE commons_test_app LOGIN PASSWORD 'commons-test-not-a-secret';
