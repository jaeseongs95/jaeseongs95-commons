CREATE TABLE app.note (id BIGINT NOT NULL, body VARCHAR(100) NOT NULL, PRIMARY KEY (id));
CREATE INDEX app.note_mig_ix ON app.note (body DESC);
