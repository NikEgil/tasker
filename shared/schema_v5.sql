-- Tasker SQLite schema v5.
-- This file is the single source of truth for both the Windows/Python
-- implementation and the Android/Kotlin implementation.

CREATE TABLE IF NOT EXISTS meta (
    key   TEXT PRIMARY KEY,
    value TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS projects (
    id         TEXT PRIMARY KEY,
    name       TEXT NOT NULL,
    color      TEXT NOT NULL,
    position   INTEGER NOT NULL DEFAULT 0,
    archived   INTEGER NOT NULL DEFAULT 0,
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS tasks (
    id          TEXT PRIMARY KEY,
    project_id  TEXT NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    title       TEXT NOT NULL,
    description TEXT NOT NULL DEFAULT '',
    status      TEXT NOT NULL DEFAULT 'urgent'
                CHECK (status IN ('urgent', 'later', 'done')),
    position    INTEGER NOT NULL DEFAULT 0,
    created_at  TEXT NOT NULL,
    updated_at  TEXT NOT NULL,
    done_at     TEXT,
    scheduled_date TEXT,
    scheduled_end_date TEXT,
    calendar_order INTEGER
);

CREATE TABLE IF NOT EXISTS messages (
    id         TEXT PRIMARY KEY,
    project_id TEXT NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    body       TEXT NOT NULL DEFAULT '',
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS attachments (
    id           TEXT PRIMARY KEY,
    message_id   TEXT NOT NULL REFERENCES messages(id) ON DELETE CASCADE,
    project_id   TEXT NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    filename     TEXT NOT NULL,
    mime         TEXT NOT NULL,
    size         INTEGER NOT NULL,
    storage_path TEXT NOT NULL,
    created_at   TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_tasks_project_status
    ON tasks(project_id, status, position);
CREATE INDEX IF NOT EXISTS idx_messages_project_created
    ON messages(project_id, created_at);
CREATE INDEX IF NOT EXISTS idx_attachments_message
    ON attachments(message_id);
CREATE INDEX IF NOT EXISTS idx_attachments_project
    ON attachments(project_id);
CREATE INDEX IF NOT EXISTS idx_tasks_scheduled
    ON tasks(scheduled_date);
CREATE INDEX IF NOT EXISTS idx_tasks_scheduled_end
    ON tasks(scheduled_end_date);
CREATE INDEX IF NOT EXISTS idx_tasks_calendar_order
    ON tasks(calendar_order);
