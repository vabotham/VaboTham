-- V4__perf_indexes.sql (idx_boards_user_id_active) and V6__sync_rev.sql (idx_boards_user_sync)
-- both index ON boards (user_id, id) WHERE deleted_at IS NULL. Drop the duplicate.
DROP INDEX IF EXISTS idx_boards_user_sync;
