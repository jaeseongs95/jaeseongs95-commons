-- Runs once, on an empty data folder (the image runs the *.sql files of /docker-entrypoint-initdb.d with psql, as the superuser): the account and the database of
-- the database tests. CREATEDB lets the test support copy a migrated template database for each test class. The password is the public test value of ../test.pw,
-- which the build reads; the two must stay the same.
CREATE ROLE commons_test LOGIN CREATEDB PASSWORD 'commons-test-not-a-secret';
CREATE DATABASE commons_test OWNER commons_test ENCODING 'UTF8';
REVOKE ALL ON DATABASE commons_test FROM PUBLIC;
