-- In this product a schema is a database: the database commons_test in utf8mb4 with exact comparison, and full rights on it for the test account, which the image
-- made from its environment before this runs.
CREATE DATABASE commons_test CHARACTER SET utf8mb4 COLLATE utf8mb4_bin;
GRANT ALL PRIVILEGES ON `commons\_test`.* TO 'commons_test'@'%';
-- The databases that a lease makes beside it.
GRANT ALL PRIVILEGES ON `commons\_test\_tl\_%`.* TO 'commons_test'@'%';
-- The tests read who waits for whom (the session queries of the SQL dialect).
GRANT SELECT ON performance_schema.* TO 'commons_test'@'%';
