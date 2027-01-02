CREATE INDEX idx_content_translations_reusable
    ON content_translations (resource_type, resource_id, parent_id, room_id, source_version,
        target_language, prompt_version, status, expires_at);
