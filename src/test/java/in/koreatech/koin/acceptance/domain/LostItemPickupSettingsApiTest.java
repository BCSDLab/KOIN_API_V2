package in.koreatech.koin.acceptance.domain;

import static in.koreatech.koin.domain.community.article.service.LostItemArticleService.LOST_ITEM_BOARD_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import in.koreatech.koin.acceptance.AcceptanceTest;
import in.koreatech.koin.domain.community.article.dto.LostItemArticleRequest;
import in.koreatech.koin.domain.community.article.model.Article;
import in.koreatech.koin.domain.community.article.model.Board;
import in.koreatech.koin.domain.community.article.repository.ArticleRepository;
import in.koreatech.koin.domain.user.model.User;
import in.koreatech.koin.domain.user.model.UserType;
import in.koreatech.koin.domain.user.repository.UserRepository;
import in.koreatech.koin.global.auth.JwtProvider;

class LostItemPickupSettingsApiTest extends AcceptanceTest {

    private static final String PATH = "/users/me/lost-item-pickup";
    private static final String DEFAULT_SETTINGS = """
        {"enabled":false,"pickup_location":null,"pickup_hours":null,"additional_note":null}
        """;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JwtProvider jwtProvider;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ArticleRepository articleRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void 본인_단체_설정만_저장하며_표시를_꺼도_입력한_안내를_다시_조회한다() throws Exception {
        User account = createAccount("pickup-owner");
        User other = createAccount("pickup-other");
        registerOrganization(account, false);
        registerOrganization(other, false);

        getSettings(account).andExpect(status().isOk()).andExpect(content().json(DEFAULT_SETTINGS, true));

        saveSettings(account, """
            {"enabled":true,"pickup_location":"  본관 1층  ","pickup_hours":"평일 09:00~16:00","additional_note":"학생증 지참"}
            """).andExpect(status().isOk()).andExpect(content().json("""
            {"enabled":true,"pickup_location":"본관 1층","pickup_hours":"평일 09:00~16:00","additional_note":"학생증 지참"}
            """, true));
        entityManager.flush();
        entityManager.clear();
        getSettings(account).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true));

        saveSettings(account, """
            {"enabled":false,"pickup_location":"본관 1층","pickup_hours":"평일 09:00~16:00","additional_note":"  "}
            """).andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();

        getSettings(account).andExpect(status().isOk()).andExpect(content().json("""
            {"enabled":false,"pickup_location":"본관 1층","pickup_hours":"평일 09:00~16:00","additional_note":null}
            """, true));
        getSettings(other).andExpect(status().isOk()).andExpect(content().json(DEFAULT_SETTINGS, true));
        assertThat(jdbcTemplate.queryForObject("SELECT location FROM organizations WHERE user_id = ?", String.class,
            account.getId())).isEqualTo("기존 안내 장소");
    }

    @Test
    void 표시를_끄면_장소와_시간_없이도_저장할_수_있다() throws Exception {
        User account = createAccount("pickup-disabled");
        registerOrganization(account, false);

        saveSettings(account, """
            {"enabled":false,"additional_note":"추가 안내만 입력"}
            """).andExpect(status().isOk()).andExpect(content().json("""
            {"enabled":false,"pickup_location":null,"pickup_hours":null,"additional_note":"추가 안내만 입력"}
            """, true));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"enabled\":true,\"pickup_hours\":\"평일\"}",
        "{\"enabled\":true,\"pickup_location\":\"본관\",\"pickup_hours\":\"   \"}",
        "{\"pickup_location\":\"본관\",\"pickup_hours\":\"평일\"}"
    })
    void 표시_여부가_없거나_켜면서_필수_입력을_비우면_기존_설정을_유지한다(String request) throws Exception {
        User account = createAccount("pickup-invalid-input");
        registerOrganization(account, false);
        saveSettings(account, """
            {"enabled":true,"pickup_location":"본관","pickup_hours":"평일"}
            """).andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();

        saveSettings(account, request).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST_BODY"));
        entityManager.flush();
        entityManager.clear();
        getSettings(account).andExpect(status().isOk()).andExpect(content().json("""
            {"enabled":true,"pickup_location":"본관","pickup_hours":"평일","additional_note":null}
            """, true));
    }

    @ParameterizedTest
    @ValueSource(strings = {"pickup_location", "pickup_hours", "additional_note"})
    void 입력_길이_상한을_넘겨_저장할_수_없다(String field) throws Exception {
        User account = createAccount("pickup-too-long");
        registerOrganization(account, false);
        int limit = field.equals("additional_note") ? 1000 : 255;

        saveSettings(account, "{\"enabled\":false,\"%s\":\"%s\"}".formatted(field, "가".repeat(limit + 1)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST_BODY"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void 활성_단체가_없는_계정은_조회와_저장을_할_수_없다(boolean deletedOrganization) throws Exception {
        User account = createAccount("pickup-forbidden");
        if (deletedOrganization) {
            registerOrganization(account, true);
        }

        getSettings(account).andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN_LOST_ITEM_PICKUP_SETTINGS"));
        saveSettings(account, "{\"enabled\":false}").andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN_LOST_ITEM_PICKUP_SETTINGS"));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void 저장_트랜잭션이_시작된_뒤_다른_트랜잭션에서_삭제한_단체는_되살리지_않는다() {
        var independent = new TransactionTemplate(transactionManager);
        independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        User account = independent.execute(status -> {
            User user = createAccount("pickup-delete-race");
            registerOrganization(user, false);
            return user;
        });

        try {
            var writer = new TransactionTemplate(transactionManager);
            writer.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
            writer.executeWithoutResult(status -> {
                // 저장 트랜잭션의 스냅샷을 고정한 뒤 별도 트랜잭션에서 삭제를 커밋한다.
                assertThat(isOrganizationDeleted(account)).isFalse();
                independent.executeWithoutResult(delete -> jdbcTemplate.update(
                    "UPDATE organizations SET is_deleted = true WHERE user_id = ?", account.getId()));
                assertThat(isOrganizationDeleted(account)).isFalse();

                assertDoesNotThrow(() -> saveSettings(account, """
                    {"enabled":true,"pickup_location":"본관","pickup_hours":"평일"}
                    """).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN_LOST_ITEM_PICKUP_SETTINGS")));
                status.setRollbackOnly();
            });
            assertThat(isOrganizationDeleted(account)).isTrue();
        } finally {
            independent.executeWithoutResult(status -> {
                jdbcTemplate.update("DELETE FROM organizations WHERE user_id = ?", account.getId());
                userRepository.delete(account);
            });
        }
    }

    private Boolean isOrganizationDeleted(User account) {
        return jdbcTemplate.queryForObject(
            "SELECT is_deleted FROM organizations WHERE user_id = ?", Boolean.class, account.getId());
    }

    @Test
    void 같은_값으로_다시_저장해도_정상_응답한다() throws Exception {
        User account = createAccount("pickup-same-value");
        registerOrganization(account, false);

        saveSettings(account, """
            {"enabled":true,"pickup_location":"본관","pickup_hours":"평일","additional_note":"학생증 지참"}
            """).andExpect(status().isOk());

        saveSettings(account, """
            {"enabled":true,"pickup_location":"본관","pickup_hours":"평일","additional_note":"학생증 지참"}
            """).andExpect(status().isOk())
            .andExpect(content().json("""
                {"enabled":true,"pickup_location":"본관","pickup_hours":"평일","additional_note":"학생증 지참"}
                """, true));
    }

    @Test
    void 비로그인_요청은_조회와_저장을_할_수_없다() throws Exception {
        mockMvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mockMvc.perform(put(PATH).contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void 저장한_최신_안내를_이미_작성한_분실물과_습득물_상세에_반영한다() throws Exception {
        User account = createAccount("pickup-article-owner");
        registerOrganization(account, false);
        Board board = createLostItemBoard();
        Integer lostId = createLostItemArticle(board, account, "LOST");
        Integer foundId = createLostItemArticle(board, account, "FOUND");

        getArticle(lostId).andExpect(content().json("""
            {"organization":{"location":"기존 안내 장소"},"pickup_guide":null}
            """));

        saveSettings(account, """
            {"enabled":true,"pickup_location":"본관","pickup_hours":"평일","additional_note":"학생증 지참"}
            """).andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();
        for (Integer articleId : List.of(lostId, foundId)) {
            getArticle(articleId).andExpect(content().json("""
                {"organization":{"location":"기존 안내 장소"},
                 "pickup_guide":{"pickup_location":"본관","pickup_hours":"평일","additional_note":"학생증 지참"}}
                """));
        }

        saveSettings(account, """
            {"enabled":true,"pickup_location":"별관","pickup_hours":"월요일"}
            """).andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();
        getArticle(lostId).andExpect(content().json("""
            {"pickup_guide":{"pickup_location":"별관","pickup_hours":"월요일","additional_note":null}}
            """));

        saveSettings(account, """
            {"enabled":false,"pickup_location":"별관","pickup_hours":"월요일"}
            """).andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();
        getArticle(lostId).andExpect(content().json("""
            {"organization":{"location":"기존 안내 장소"},"pickup_guide":null}
            """));
    }

    @Test
    void 단체가_없거나_삭제된_작성자의_게시글은_수령_안내를_내려주지_않는다() throws Exception {
        User orgAuthor = createAccount("pickup-deleted-org-author");
        User otherAuthor = createAccount("pickup-ordinary-author");
        registerOrganization(orgAuthor, false);
        Board board = createLostItemBoard();
        Integer orgArticleId = createLostItemArticle(board, orgAuthor, "FOUND");
        Integer otherArticleId = createLostItemArticle(board, otherAuthor, "FOUND");
        saveSettings(orgAuthor, """
            {"enabled":true,"pickup_location":"본관","pickup_hours":"평일"}
            """).andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();
        getArticle(otherArticleId).andExpect(content().json("""
            {"organization":null,"pickup_guide":null}
            """));

        jdbcTemplate.update("UPDATE organizations SET is_deleted = true WHERE user_id = ?", orgAuthor.getId());
        getArticle(orgArticleId).andExpect(content().json("""
            {"organization":null,"pickup_guide":null}
            """));
    }

    private Board createLostItemBoard() {
        jdbcTemplate.update("""
            INSERT INTO boards (id, name, article_count, is_anonymous, is_deleted, is_notice, created_at, updated_at)
            VALUES (?, '분실물', 0, false, false, false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
            """, LOST_ITEM_BOARD_ID);
        return entityManager.find(Board.class, LOST_ITEM_BOARD_ID);
    }

    private Integer createLostItemArticle(Board board, User author, String type) {
        return articleRepository.save(Article.createLostItemArticle(new LostItemArticleRequest(
            type, "지갑", "학생회관", LocalDate.of(2026, 12, 1), "분실물 내용", List.of(), null, null
        ), board, author)).getId();
    }

    private ResultActions getArticle(Integer articleId) throws Exception {
        return mockMvc.perform(get("/articles/lost-item/v2/{id}", articleId)).andExpect(status().isOk());
    }

    private User createAccount(String nickname) {
        return userRepository.save(User.builder()
            .userType(UserType.GENERAL).nickname(nickname).name(nickname).loginPw("test-password")
            .isAuthed(true).isDeleted(false).build());
    }

    private void registerOrganization(User user, boolean deleted) {
        jdbcTemplate.update("""
            INSERT INTO organizations (user_id, name, location, is_deleted, created_at, updated_at)
            VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
            """, user.getId(), user.getName(), "기존 안내 장소", deleted);
    }

    private ResultActions getSettings(User user) throws Exception {
        return mockMvc.perform(get(PATH).header(HttpHeaders.AUTHORIZATION, bearer(user)));
    }

    private ResultActions saveSettings(User user, String request) throws Exception {
        return mockMvc.perform(put(PATH).header(HttpHeaders.AUTHORIZATION, bearer(user))
            .contentType(MediaType.APPLICATION_JSON).content(request));
    }

    private String bearer(User user) {
        return "Bearer " + jwtProvider.createToken(user);
    }
}
