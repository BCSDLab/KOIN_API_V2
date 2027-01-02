CREATE INDEX idx_articles_navigation_created
    ON new_articles (is_deleted, created_at, id)
    ALGORITHM=INPLACE LOCK=NONE;

CREATE INDEX idx_koreatech_articles_navigation_registered
    ON new_koreatech_articles (registered_at, article_id, is_deleted)
    ALGORITHM=INPLACE LOCK=NONE;
