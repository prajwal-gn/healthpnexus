CREATE TABLE task (
    id          UUID PRIMARY KEY,
    title       VARCHAR(200) NOT NULL,
    patient_id  VARCHAR(64) NOT NULL,
    creator_id  VARCHAR(64) NOT NULL,
    assignee_id VARCHAR(64) NOT NULL,
    due_on      DATE NOT NULL,
    status      VARCHAR(8) NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    done_at     TIMESTAMP WITH TIME ZONE
);

CREATE INDEX task_assignee ON task (assignee_id);
CREATE INDEX task_creator ON task (creator_id);
