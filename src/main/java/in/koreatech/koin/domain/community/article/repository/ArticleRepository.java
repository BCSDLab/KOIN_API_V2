package in.koreatech.koin.domain.community.article.repository;

import static in.koreatech.koin.domain.community.article.service.ArticleService.LOST_ITEM_BOARD_ID;
import static in.koreatech.koin.domain.community.article.service.ArticleService.NOTICE_BOARD_ID;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import in.koreatech.koin.domain.community.article.dto.BusArticleProjection;
import in.koreatech.koin.domain.community.article.exception.ArticleNotFoundException;
import in.koreatech.koin.domain.community.article.exception.BoardNotFoundException;
import in.koreatech.koin.domain.community.article.model.Article;
import in.koreatech.koin.domain.community.article.model.Board;
import in.koreatech.koin.domain.community.article.model.readmodel.ArticleSummary;
import jakarta.persistence.EntityNotFoundException;

public interface ArticleRepository extends Repository<Article, Integer> {

    String SELECT_WITH_PUBLICATION_DATE = """
        SELECT a.* FROM new_articles a
        LEFT JOIN new_koreatech_articles ka ON ka.article_id = a.id AND ka.is_deleted = 0
        """;
    String PUBLICATION_DATE_DESC = " ORDER BY COALESCE(ka.registered_at, a.created_at) DESC, a.id DESC ";
    String PUBLICATION_DATE_ASC = " ORDER BY COALESCE(ka.registered_at, a.created_at) ASC, a.id ASC ";
    String SELECT_WITH_CURRENT_ARTICLE = SELECT_WITH_PUBLICATION_DATE + """
        JOIN new_articles current_article ON current_article.id = :articleId AND current_article.is_deleted = 0
        LEFT JOIN new_koreatech_articles current_ka
            ON current_ka.article_id = current_article.id AND current_ka.is_deleted = 0
        """;
    String BEFORE_CURRENT_PUBLICATION = """
        WHERE a.is_deleted = 0
          AND (COALESCE(ka.registered_at, a.created_at), a.id)
            < (COALESCE(current_ka.registered_at, current_article.created_at), current_article.id)
        """;
    String AFTER_CURRENT_PUBLICATION = """
        WHERE a.is_deleted = 0
          AND (COALESCE(ka.registered_at, a.created_at), a.id)
            > (COALESCE(current_ka.registered_at, current_article.created_at), current_article.id)
        """;

    // Each date source contributes at most one candidate so the final sort only sees two rows.
    // STRAIGHT_JOIN은 조인 순서를 ka → a로 고정해 ka의 게시일 인덱스 범위가 탐색을 주도하고,
    // a는 기본 키 조회로만 검사하도록 한다.
    String ALL_NAVIGATION_START = """
        WITH current_publication AS (
            SELECT current_article.id, COALESCE(current_ka.registered_at, current_article.created_at) AS published_at
            FROM new_articles current_article
            LEFT JOIN new_koreatech_articles current_ka
                ON current_ka.article_id = current_article.id AND current_ka.is_deleted = 0
            WHERE current_article.id = :articleId AND current_article.is_deleted = 0
        )
        SELECT article.*
        FROM new_articles article
        JOIN (
            (SELECT ka.article_id AS id, ka.registered_at AS published_at
             FROM current_publication p
             JOIN new_koreatech_articles ka ON ka.is_deleted = 0
             STRAIGHT_JOIN new_articles a
                 ON a.id = ka.article_id AND a.is_deleted = 0 AND a.board_id <> :excludedBoardId
             WHERE
        """;
    String ALL_NAVIGATION_FALLBACK = """
             LIMIT 1)
            UNION ALL
            (SELECT a.id, CAST(a.created_at AS DATETIME(6)) AS published_at
             FROM current_publication p
             JOIN new_articles a ON a.is_deleted = 0 AND a.board_id <> :excludedBoardId
             LEFT JOIN new_koreatech_articles ka ON ka.article_id = a.id AND ka.is_deleted = 0
             WHERE ka.registered_at IS NULL AND
        """;
    String ALL_NAVIGATION_CLOSE_CANDIDATE = " LIMIT 1) ";
    String ALL_NAVIGATION_END = " LIMIT 1) neighbor ON neighbor.id = article.id";

    Article save(Article article);

    @Query(
        value = SELECT_WITH_PUBLICATION_DATE
            + "WHERE a.is_notice = true AND a.is_deleted = 0"
            + PUBLICATION_DATE_DESC,
        countQuery = "SELECT COUNT(*) FROM new_articles WHERE is_notice = true AND is_deleted = 0",
        nativeQuery = true
    )
    Page<Article> findAllByIsNoticeIsTrue(Pageable pageable);

    Optional<Article> findById(Integer articleId);

    List<Article> findAllByIdIn(Collection<Integer> articleIds);

    @Query("""
        SELECT new in.koreatech.koin.domain.community.article.model.readmodel.ArticleSummary(
            a.id,
            a.board.id,
            a.title
        )
        FROM Article a
        WHERE a.id IN :articleIds
        """)
    List<ArticleSummary> findAllSummariesByIdIn(@Param("articleIds") Collection<Integer> articleIds);

    Page<Article> findAll(Pageable pageable);

    @Query(
        value = SELECT_WITH_PUBLICATION_DATE
            + "WHERE a.board_id <> :boardId AND a.is_deleted = 0"
            + PUBLICATION_DATE_DESC,
        countQuery = "SELECT COUNT(*) FROM new_articles WHERE board_id <> :boardId AND is_deleted = 0",
        nativeQuery = true
    )
    Page<Article> findAllByBoardIdNot(@Param("boardId") Integer boardId, Pageable pageable);

    @Query(
        value = SELECT_WITH_PUBLICATION_DATE
            + "WHERE a.board_id = :boardId AND a.is_deleted = 0"
            + PUBLICATION_DATE_DESC,
        countQuery = "SELECT COUNT(*) FROM new_articles a WHERE a.board_id = :boardId AND a.is_deleted = 0",
        nativeQuery = true
    )
    Page<Article> findAllByBoardId(@Param("boardId") Integer boardId, Pageable pageable);

    Page<Article> findAllByIdIn(List<Integer> articleIds, PageRequest pageRequest);

    @Query("""
        SELECT a
        FROM Article a
        LEFT JOIN FETCH a.koinArticle k
        LEFT JOIN FETCH k.user
        LEFT JOIN FETCH a.koreatechArticle
        LEFT JOIN FETCH a.lostItemArticle l
        LEFT JOIN FETCH l.author
        LEFT JOIN FETCH a.koinNotice
        WHERE a.id IN :ids
        AND a.board.id <> :excludedBoardId
        """)
    List<Article> findAllForHotArticlesByIdInExcludingBoardId(@Param("ids") List<Integer> ids,
        @Param("excludedBoardId") Integer excludedBoardId);

    default Article getById(Integer articleId) {
        Article found = findById(articleId)
            .orElseThrow(() -> ArticleNotFoundException.withDetail("articleId: " + articleId));
        try {
            found.getBoard().getName();
        } catch (EntityNotFoundException e) {
            throw BoardNotFoundException.withDetail("articleId: " + articleId);
        }
        return found;
    }

    @Query(
        value = "SELECT a.* FROM new_articles a JOIN lost_item_articles la ON a.id = la.article_id WHERE la.type = :type AND a.is_deleted = 0",
        countQuery = "SELECT COUNT(*) FROM new_articles a JOIN lost_item_articles la ON a.id = la.article_id WHERE la.type = :type AND a.is_deleted = 0",
        nativeQuery = true
    )
    Page<Article> findAllByLostItemArticleType(@Param("type") String type, PageRequest pageRequest);

    @Query(
        value = SELECT_WITH_PUBLICATION_DATE
            + "WHERE a.board_id = :boardId AND MATCH(a.title) AGAINST(CONCAT(:query, '*') IN BOOLEAN MODE) "
            + "AND a.is_deleted = false"
            + PUBLICATION_DATE_DESC,
        countQuery = "SELECT count(*) FROM new_articles WHERE board_id = :boardId AND MATCH(title) AGAINST(CONCAT(:query, '*') IN BOOLEAN MODE) AND is_deleted = false",
        nativeQuery = true
    )
    Page<Article> findAllByBoardIdAndTitleContaining(@Param("boardId") Integer boardId, @Param("query") String query, Pageable pageable);

    @Query(
        value = SELECT_WITH_PUBLICATION_DATE
            + "WHERE MATCH(a.title) AGAINST(CONCAT(:query, '*') IN BOOLEAN MODE) "
            + "AND a.board_id <> :excludedBoardId AND a.is_deleted = false"
            + PUBLICATION_DATE_DESC,
        countQuery = "SELECT count(*) FROM new_articles WHERE MATCH(title) AGAINST(CONCAT(:query, '*') IN BOOLEAN MODE) AND board_id <> :excludedBoardId AND is_deleted = false",
        nativeQuery = true
    )
    Page<Article> findAllByTitleContainingExcludingBoardId(@Param("query") String query,
        @Param("excludedBoardId") Integer excludedBoardId, Pageable pageable);

    @Query(
        value = SELECT_WITH_PUBLICATION_DATE
            + "WHERE a.is_notice = true AND MATCH(a.title) AGAINST(CONCAT(:query, '*') IN BOOLEAN MODE) "
            + "AND a.is_deleted = false"
            + PUBLICATION_DATE_DESC,
        countQuery = "SELECT count(*) FROM new_articles WHERE is_notice = true AND MATCH(title) AGAINST(CONCAT(:query, '*') IN BOOLEAN MODE) AND is_deleted = false",
        nativeQuery = true
    )
    Page<Article> findAllByIsNoticeIsTrueAndTitleContaining(@Param("query") String query, Pageable pageable);

    Long countBy();

    Long countByBoardIdNot(Integer boardId);

    @Query(value = SELECT_WITH_CURRENT_ARTICLE + BEFORE_CURRENT_PUBLICATION
        + "AND a.is_notice = true" + PUBLICATION_DATE_DESC + "LIMIT 1", nativeQuery = true)
    Optional<Article> findPreviousNoticeArticle(@Param("articleId") Integer articleId);

    @Query(value = SELECT_WITH_CURRENT_ARTICLE + BEFORE_CURRENT_PUBLICATION
        + "AND a.board_id = :boardId" + PUBLICATION_DATE_DESC + "LIMIT 1", nativeQuery = true)
    Optional<Article> findPreviousArticle(@Param("articleId") Integer articleId, @Param("boardId") Integer boardId);

    @Query(value = ALL_NAVIGATION_START + """
            ka.registered_at <= p.published_at
            AND (ka.registered_at < p.published_at OR ka.article_id < p.id)
            ORDER BY ka.registered_at DESC, ka.article_id DESC
        """ + ALL_NAVIGATION_FALLBACK + """
            a.created_at <= p.published_at
            AND (a.created_at < p.published_at OR a.id < p.id)
            ORDER BY a.created_at DESC, a.id DESC
        """ + ALL_NAVIGATION_CLOSE_CANDIDATE
        + "ORDER BY published_at DESC, id DESC" + ALL_NAVIGATION_END, nativeQuery = true)
    Optional<Article> findPreviousAllArticle(@Param("articleId") Integer articleId,
        @Param("excludedBoardId") Integer excludedBoardId);

    @Query(value = SELECT_WITH_CURRENT_ARTICLE + AFTER_CURRENT_PUBLICATION
        + "AND a.is_notice = true" + PUBLICATION_DATE_ASC + "LIMIT 1", nativeQuery = true)
    Optional<Article> findNextNoticeArticle(@Param("articleId") Integer articleId);

    @Query(value = SELECT_WITH_CURRENT_ARTICLE + AFTER_CURRENT_PUBLICATION
        + "AND a.board_id = :boardId" + PUBLICATION_DATE_ASC + "LIMIT 1", nativeQuery = true)
    Optional<Article> findNextArticle(@Param("articleId") Integer articleId, @Param("boardId") Integer boardId);

    @Query(value = ALL_NAVIGATION_START + """
            ka.registered_at >= p.published_at
            AND (ka.registered_at > p.published_at OR ka.article_id > p.id)
            ORDER BY ka.registered_at ASC, ka.article_id ASC
        """ + ALL_NAVIGATION_FALLBACK + """
            a.created_at >= p.published_at
            AND (a.created_at > p.published_at OR a.id > p.id)
            ORDER BY a.created_at ASC, a.id ASC
        """ + ALL_NAVIGATION_CLOSE_CANDIDATE
        + "ORDER BY published_at ASC, id ASC" + ALL_NAVIGATION_END, nativeQuery = true)
    Optional<Article> findNextAllArticle(@Param("articleId") Integer articleId,
        @Param("excludedBoardId") Integer excludedBoardId);

    default Article getPreviousArticle(Board board, Article article) {
        if (board.isNotice() && board.getId().equals(NOTICE_BOARD_ID)) {
            return findPreviousNoticeArticle(article.getId()).orElse(null);
        }
        return findPreviousArticle(article.getId(), board.getId()).orElse(null);
    }

    default Article getPreviousAllArticle(Article article) {
        return findPreviousAllArticle(article.getId(), LOST_ITEM_BOARD_ID).orElse(null);
    }

    default Article getNextArticle(Board board, Article article) {
        if (board.isNotice() && board.getId().equals(NOTICE_BOARD_ID)) {
            return findNextNoticeArticle(article.getId()).orElse(null);
        }
        return findNextArticle(article.getId(), board.getId()).orElse(null);
    }

    default Article getNextAllArticle(Article article) {
        return findNextAllArticle(article.getId(), LOST_ITEM_BOARD_ID).orElse(null);
    }

    @Query("""
            SELECT a FROM Article a
            LEFT JOIN FETCH a.koreatechArticle ka
            LEFT JOIN FETCH a.koinArticle k
            LEFT JOIN FETCH k.user
            LEFT JOIN FETCH a.lostItemArticle l
            LEFT JOIN FETCH l.author
            LEFT JOIN FETCH a.koinNotice
            WHERE (
                (ka IS NOT NULL AND ka.registeredAt > :registeredAt)
                OR (ka IS NULL AND a.createdAt > :registeredAt)
            )
            AND a.isDeleted = false
            AND a.board.id <> :excludedBoardId
            ORDER BY (a.hit + COALESCE(ka.portalHit, 0)) DESC, a.id DESC
        """)
    List<Article> findMostHitArticlesExcludingBoardId(@Param("registeredAt") LocalDate registeredAt,
        Pageable pageable, @Param("excludedBoardId") Integer excludedBoardId);

    @Query(value = "SELECT a.* FROM new_articles a "
        + "LEFT JOIN new_koreatech_articles ka ON ka.article_id = a.id "
        + "WHERE ( "
        + "    (ka.article_id IS NOT NULL AND ka.registered_at > :registeredAt) "
        + "    OR (ka.article_id IS NULL AND a.created_at > :registeredAt) "
        + ") "
        + "AND a.board_id <> :excludedBoardId "
        + "AND a.is_deleted = false ", nativeQuery = true)
    List<Article> findAllByRegisteredAtIsAfterExcludingBoardId(@Param("registeredAt") LocalDate registeredAt,
        @Param("excludedBoardId") Integer excludedBoardId);

    @Query("SELECT a.title FROM Article a WHERE a.id = :id")
    String getTitleById(@Param("id") Integer id);

    @Query(value = """
        SELECT a.id
        FROM new_articles a
        JOIN boards b ON b.id = a.board_id AND b.is_deleted = false
        LEFT JOIN article_ai_summaries s ON s.article_id = a.id AND s.is_deleted = false
        WHERE a.is_deleted = false
          AND a.board_id <> :excludedBoardId
          AND s.id IS NULL
        ORDER BY a.id DESC
        LIMIT :limit
        """, nativeQuery = true)
    List<Integer> findArticleIdsWithoutAiSummary(
        @Param("excludedBoardId") Integer excludedBoardId,
        @Param("limit") int limit
    );

    @Query("""
        SELECT DISTINCT a
        FROM Article a
        LEFT JOIN FETCH a.board
        LEFT JOIN FETCH a.attachments
        LEFT JOIN FETCH a.koreatechArticle
        LEFT JOIN FETCH a.koinArticle k
        LEFT JOIN FETCH k.user
        LEFT JOIN FETCH a.lostItemArticle l
        LEFT JOIN FETCH l.author
        LEFT JOIN FETCH a.koinNotice
        WHERE a.id IN :ids
        """)
    List<Article> findAllByIdInForAiSummary(@Param("ids") List<Integer> ids);

    @Query("""
        SELECT new in.koreatech.koin.domain.community.article.dto.BusArticleProjection(
            a.id, a.title, a.createdAt
        )
        FROM Article a
        WHERE (
            a.title LIKE '%통학버스%'
            OR a.title LIKE '%등교버스%'
            OR a.title LIKE '%셔틀버스%'
            OR a.title LIKE '%하교버스%'
        )
        AND a.isNotice = true
        ORDER BY a.createdAt DESC
        """)
    List<BusArticleProjection> findBusArticlesTop5OrderByCreatedAtDesc(Pageable pageable);
}
