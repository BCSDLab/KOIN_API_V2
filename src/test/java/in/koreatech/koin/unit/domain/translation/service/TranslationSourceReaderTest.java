package in.koreatech.koin.unit.domain.translation.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.Optional;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import in.koreatech.koin.domain.community.article.model.Article;
import in.koreatech.koin.domain.community.article.model.Board;
import in.koreatech.koin.domain.community.article.model.KoreatechArticle;
import in.koreatech.koin.domain.community.article.repository.ArticleRepository;
import in.koreatech.koin.domain.community.article.repository.LostItemArticleRepository;
import in.koreatech.koin.domain.community.article.service.ArticleContentResolver;
import in.koreatech.koin.domain.community.article.service.summary.ArticleAiSummaryService;
import in.koreatech.koin.domain.community.lostitem.chatmessage.repository.ChatMessageRedisRepository;
import in.koreatech.koin.domain.community.lostitem.chatroom.model.LostItemChatRoomInfoEntity;
import in.koreatech.koin.domain.community.lostitem.chatroom.repository.LostItemChatRoomInfoRepository;
import in.koreatech.koin.domain.community.lostitem.chatroom.service.LostItemChatUserBlockService;
import in.koreatech.koin.domain.team.recruitment.model.TeamRecruitment;
import in.koreatech.koin.domain.team.recruitment.model.TeamRecruitmentChatRoom;
import in.koreatech.koin.domain.team.recruitment.repository.*;
import in.koreatech.koin.domain.translation.model.*;
import in.koreatech.koin.domain.translation.service.*;
import in.koreatech.koin.domain.user.model.User;
import in.koreatech.koin.domain.user.repository.UserRepository;
import in.koreatech.koin.global.auth.exception.AuthorizationException;
import in.koreatech.koin.global.code.ApiResponseCode;
import in.koreatech.koin.global.exception.CustomException;

@ExtendWith(MockitoExtension.class)
class TranslationSourceReaderTest {
    @Mock ArticleRepository articleRepository;
    @Mock LostItemArticleRepository lostItemArticleRepository;
    @Mock ArticleAiSummaryService summaryService;
    @Mock ArticleContentResolver articleContentResolver;
    @Spy D1NoticeArticleClient d1NoticeArticleClient = new D1NoticeArticleClient(true);
    @Mock TeamRecruitmentRepository recruitmentRepository;
    @Mock LostItemChatRoomInfoRepository lostItemRoomRepository;
    @Mock LostItemChatUserBlockService blockService;
    @Mock ChatMessageRedisRepository lostItemMessageRepository;
    @Mock TeamRecruitmentChatRoomRepository teamRoomRepository;
    @Mock TeamRecruitmentChatMemberRepository teamMemberRepository;
    @Mock TeamRecruitmentChatMessageRepository teamMessageRepository;
    @Mock UserRepository userRepository;
    @Mock in.koreatech.koin.domain.community.article.repository.CommentRepository commentRepository;
    @Mock in.koreatech.koin.domain.callvan.repository.CallvanPostRepository callvanPostRepository;
    @Mock in.koreatech.koin.domain.callvan.repository.CallvanParticipantRepository callvanParticipantRepository;
    @InjectMocks TranslationSourceReader reader;

    @Test
    void lostItemNonmemberRejectedBeforeBlockOrMessageLookup() {
        when(userRepository.getById(7)).thenReturn(mock(User.class));
        var room = mock(LostItemChatRoomInfoEntity.class);
        when(room.getAuthorId()).thenReturn(1);
        when(room.getOwnerId()).thenReturn(2);
        when(lostItemRoomRepository.getByArticleIdAndChatRoomId(1, 2)).thenReturn(room);
        assertThatThrownBy(() -> reader.load(TranslationResource.message(TranslationType.LOST_ITEM_MESSAGE, 1, 2, "3"), 7))
            .isInstanceOf(AuthorizationException.class);
        verifyNoInteractions(blockService, lostItemMessageRepository);
    }

    @Test
    void teamNonmemberCannotReadMessage() {
        when(userRepository.getById(7)).thenReturn(mock(User.class));
        var room = mock(TeamRecruitmentChatRoom.class);
        var recruitment = mock(TeamRecruitment.class);
        when(recruitment.getId()).thenReturn(1);
        when(room.getRecruitment()).thenReturn(recruitment);
        when(teamRoomRepository.findById(2)).thenReturn(Optional.of(room));
        assertThatThrownBy(() -> reader.load(TranslationResource.message(TranslationType.RECRUITMENT_MESSAGE, 1, 2, "3"), 7))
            .isInstanceOfSatisfying(CustomException.class, error ->
                assertThat(error.getErrorCode()).isEqualTo(ApiResponseCode.TEAM_RECRUITMENT_CHAT_FORBIDDEN));
        verifyNoInteractions(teamMessageRepository);
    }

    @Test
    void articleBodyTranslatesOnlyTextAndKeepsHtmlAndSourceVersion() {
        String html = "<style>.notice{color:red}</style><p class='notice'>모집 안내 <a href='/apply'>신청하기</a><img src='/photo.png' alt='사진'></p><script>doNotTranslate()</script>";
        var article = mock(in.koreatech.koin.domain.community.article.model.Article.class);
        when(articleRepository.getById(10)).thenReturn(article);
        when(article.getContent()).thenReturn("https://static.test/notice.html");
        when(articleContentResolver.resolve("https://static.test/notice.html")).thenReturn(html);
        var source = reader.load(TranslationResource.article(TranslationType.ARTICLE_CONTENT, 10), null);
        assertThat(source.version()).isEqualTo(TranslationSourceVersion.of(TranslationSourceFields.message(html)));
        assertThat(source.texts()).containsOnlyKeys("text_0", "text_1");
        String translated = ArticleHtmlTranslation.restore(html,
            java.util.Map.of("text_0", "Recruitment <img src=x onerror=alert(1)>", "text_1", "Apply"));
        var document = org.jsoup.Jsoup.parse(translated);
        assertThat(document.select("img")).hasSize(1);
        assertThat(document.selectFirst("a").attr("href")).isEqualTo("/apply");
        assertThat(document.selectFirst("img").attr("alt")).isEqualTo("사진");
        assertThat(document.selectFirst("style").data()).isEqualTo(".notice{color:red}");
        assertThat(document.selectFirst("script").data()).isEqualTo("doNotTranslate()");
        assertThat(document.selectFirst("p").text()).contains("<img src=x onerror=alert(1)>");
    }

    @Test
    void d1ArticleAndSummaryUseReadOnlySourceWithoutLegacyRepository() throws Exception {
        int id = 1_000_000_001;
        var payload = new ObjectMapper().readTree("""
            {"id":1000000001,"board_id":5,"content":"<p>학교 공지</p>",
             "ai_summary":{"status":"SUCCESS","items":[{"icon":"📅","text":"신청은 내일까지"}]}}
            """);
        doReturn(payload).when(d1NoticeArticleClient).get(id);

        var content = reader.load(TranslationResource.article(TranslationType.ARTICLE_CONTENT, id), null);
        assertThat(content.data()).isEqualTo(TranslationSourceFields.message("<p>학교 공지</p>"));
        assertThat(content.texts()).containsEntry("text_0", "학교 공지");

        var summary = reader.load(TranslationResource.article(TranslationType.ARTICLE_SUMMARY, id), null);
        assertThat(summary.version()).isEqualTo(TranslationSourceVersion.of(
            TranslationSourceFields.summary(java.util.List.of(
                java.util.Map.of("icon", "📅", "text", "신청은 내일까지")))));
        assertThat(summary.texts()).containsEntry("item_0", "신청은 내일까지");
        verifyNoInteractions(articleRepository, summaryService, articleContentResolver);
    }

    @Test
    void migratedSchoolNoticeUsesD1ForBothContentAndSummary() throws Exception {
        var article = mock(Article.class);
        var board = mock(Board.class);
        when(articleRepository.getById(22396)).thenReturn(article);
        when(article.getKoreatechArticle()).thenReturn(mock(KoreatechArticle.class));
        when(article.getBoard()).thenReturn(board);
        when(board.getId()).thenReturn(5);
        doReturn(new ObjectMapper().readTree("""
            {"id":22396,"board_id":5,"content":"<p>변경된 본문</p>",
             "ai_summary":{"status":"SUCCESS","items":[{"icon":"notice","text":"변경된 요약"}]}}
            """)).when(d1NoticeArticleClient).get(22396);

        var content = reader.load(TranslationResource.article(TranslationType.ARTICLE_CONTENT, 22396), null);
        var summary = reader.load(TranslationResource.article(TranslationType.ARTICLE_SUMMARY, 22396), null);

        assertThat(content.texts()).containsEntry("text_0", "변경된 본문");
        assertThat(summary.texts()).containsEntry("item_0", "변경된 요약");
        verifyNoInteractions(summaryService, articleContentResolver);
    }

    @Test
    void d1SummaryNotReadyDoesNotTranslate() throws Exception {
        int id = 1_000_000_002;
        doReturn(new ObjectMapper().readTree("""
            {"id":1000000002,"board_id":6,"content":"본문","ai_summary":{"status":"PENDING","items":[]}}
            """)).when(d1NoticeArticleClient).get(id);
        var source = reader.load(TranslationResource.article(TranslationType.ARTICLE_SUMMARY, id), null);
        assertThat(source.unavailableReason()).isEqualTo(TranslationReason.SOURCE_NOT_READY);
        verifyNoInteractions(articleRepository);
    }

    @Test
    void commentUsesParentBindingAndExpiredCallvanRequiresParticipation() {
        when(articleRepository.getById(10)).thenReturn(mock(in.koreatech.koin.domain.community.article.model.Article.class));
        when(commentRepository.findByIdAndArticle_Id(3, 10)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> reader.load(new TranslationResource(TranslationType.ARTICLE_COMMENT, "3", 10, 0), null))
            .isInstanceOfSatisfying(CustomException.class, error ->
                assertThat(error.getErrorCode()).isEqualTo(ApiResponseCode.TRANSLATION_SOURCE_NOT_FOUND));
        var post = mock(in.koreatech.koin.domain.callvan.model.CallvanPost.class);
        when(callvanPostRepository.getById(4)).thenReturn(post);
        when(post.getId()).thenReturn(4);
        when(post.isExpired()).thenReturn(true);
        when(userRepository.getById(7)).thenReturn(mock(User.class));
        assertThatThrownBy(() -> reader.load(TranslationResource.article(TranslationType.CALLVAN_POST, 4), 7))
            .isInstanceOfSatisfying(CustomException.class, error ->
                assertThat(error.getErrorCode()).isEqualTo(ApiResponseCode.NOT_FOUND_ARTICLE));
    }
}
