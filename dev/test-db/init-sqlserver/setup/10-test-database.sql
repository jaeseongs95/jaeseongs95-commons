-- Run by the image once, on an empty data folder, with sqlcmd, which takes $(MSSQL_PASSWORD) from the environment the entry point set. A database in a UTF-8
-- collation that compares exactly, and the login commons_test with CONTROL on it. The schema commons_test is the account's default, so the tables a test makes
-- without a schema name are in it.
CREATE DATABASE commons_test COLLATE Latin1_General_100_BIN2_UTF8;
GO
CREATE LOGIN commons_test WITH PASSWORD = '$(MSSQL_PASSWORD)', CHECK_POLICY = ON;
GO
-- A server permission, granted in master: the tests read who waits for whom (sys.dm_exec_requests, the session queries of the SQL dialect).
GRANT VIEW SERVER STATE TO commons_test;
GO
-- A lease may make a database of its own beside the named one.
ALTER SERVER ROLE dbcreator ADD MEMBER commons_test;
GO
USE commons_test;
GO
CREATE USER commons_test FOR LOGIN commons_test WITH DEFAULT_SCHEMA = commons_test;
GO
CREATE SCHEMA commons_test AUTHORIZATION commons_test;
GO
GRANT CONTROL TO commons_test;
GO
