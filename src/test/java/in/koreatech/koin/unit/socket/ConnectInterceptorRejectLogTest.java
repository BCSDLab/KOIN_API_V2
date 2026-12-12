package in.koreatech.koin.unit.socket;

import static java.util.stream.Collectors.joining;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.web.socket.WebSocketSession;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import in.koreatech.koin.domain.chat.service.ChatPresenceService;
import in.koreatech.koin.domain.chat.service.ChatService;
import in.koreatech.koin.domain.community.lostitem.chatroom.service.LostItemChatAccessService;
import in.koreatech.koin.domain.user.model.User;
import in.koreatech.koin.domain.user.repository.UserRepository;
import in.koreatech.koin.domain.user.web.service.WebAuthService;
import in.koreatech.koin.global.auth.JwtProvider;
import in.koreatech.koin.global.auth.WebCsrfTokenProvider;
import in.koreatech.koin.socket.interceptor.ConnectInterceptor;
import in.koreatech.koin.socket.session.service.ChatSocketSessionRegistry;
import in.koreatech.koin.socket.session.service.WebSocketUserSessionService;

class ConnectInterceptorRejectLogTest {

    private final JwtProvider jwt = mock(JwtProvider.class);
    private final UserRepository users = mock(UserRepository.class);
    private final WebSocketSession transport = mock(WebSocketSession.class);
    private final Logger logger = (Logger)LoggerFactory.getLogger(ConnectInterceptor.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private ChatSocketSessionRegistry sessions;
    private ConnectInterceptor inbound;

    @BeforeEach
    void setUp() {
        sessions = new ChatSocketSessionRegistry(jwt, mock(WebAuthService.class), mock(WebCsrfTokenProvider.class),
            users, mock(ChatService.class), mock(ChatPresenceService.class), mock(ApplicationEventPublisher.class),
            mock(WebSocketUserSessionService.class), mock(LostItemChatAccessService.class));
        when(transport.getId()).thenReturn("session");
        when(transport.isOpen()).thenReturn(true);
        sessions.transportEstablished(transport);
        inbound = new ConnectInterceptor(sessions);
        when(jwt.getUserId("mobile")).thenReturn(7);
        User user = mock(User.class);
        when(user.getId()).thenReturn(7);
        when(users.getById(7)).thenReturn(user);
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(appender);
        appender.stop();
    }

    @Test
    void 다른_사용자의_채팅_목록_구독이_거부되면_명령과_거부_지점을_WARN으로_남긴다() {
        connect();
        StompHeaderAccessor headers = headers(StompCommand.SUBSCRIBE);
        headers.setSubscriptionId("sub");
        headers.setDestination("/topic/chatroom/list/8");

        assertThatThrownBy(() -> inbound.preSend(message(headers), null)).isInstanceOf(RuntimeException.class);

        assertThat(appender.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage())
                .contains("session=session", "command=SUBSCRIBE", "error=AuthenticationException",
                    "ChatSocketSessionRegistry.validateDestination")
                .doesNotContain("destination=", "/topic/chatroom/list/8");
        });
    }

    @Test
    void 잘못된_목적지의_입력값을_거부_로그에_남기지_않는다() {
        String destination = "/invalid/private-marker";
        connect();
        StompHeaderAccessor headers = headers(StompCommand.SUBSCRIBE);
        headers.setSubscriptionId("sub");
        headers.setDestination(destination);

        assertThatThrownBy(() -> inbound.preSend(message(headers), null)).isInstanceOf(RuntimeException.class);

        assertThat(appender.list).singleElement().satisfies(event ->
            assertThat(event.getFormattedMessage())
                .contains("command=SUBSCRIBE", "error=AuthenticationException")
                .doesNotContain("destination=", "private-marker"));
    }

    @Test
    void 닫힌_연결의_heartbeat가_거부되면_HEARTBEAT로_남긴다() {
        connect();
        sessions.disconnect("session");
        StompHeaderAccessor heartbeat = StompHeaderAccessor.createForHeartbeat();
        heartbeat.setSessionId("session");
        heartbeat.setLeaveMutable(true);

        assertThatThrownBy(() -> inbound.preSend(message(heartbeat), null)).isInstanceOf(RuntimeException.class);

        assertThat(messages()).contains("command=HEARTBEAT", "ChatSocketSessionRegistry.connection");
    }

    @Test
    void CONNECT_거부_로그에_토큰을_남기지_않는다() {
        when(jwt.getUserId("expired-secret-token")).thenThrow(new IllegalStateException("expired-secret-token"));
        StompHeaderAccessor headers = headers(StompCommand.CONNECT);
        headers.setNativeHeader("Authorization", "Bearer expired-secret-token");

        assertThatThrownBy(() -> inbound.preSend(message(headers), null)).isInstanceOf(IllegalStateException.class);

        assertThat(messages()).contains("command=CONNECT", "error=IllegalStateException")
            .doesNotContain("expired-secret-token");
    }

    private void connect() {
        StompHeaderAccessor headers = headers(StompCommand.CONNECT);
        headers.setNativeHeader("Authorization", "mobile");
        inbound.preSend(message(headers), null);
    }

    private StompHeaderAccessor headers(StompCommand command) {
        StompHeaderAccessor headers = StompHeaderAccessor.create(command);
        headers.setSessionId("session");
        headers.setSessionAttributes(new HashMap<>());
        headers.setLeaveMutable(true);
        return headers;
    }

    private Message<byte[]> message(StompHeaderAccessor headers) {
        return MessageBuilder.createMessage(new byte[0], headers.getMessageHeaders());
    }

    private String messages() {
        return appender.list.stream().map(ILoggingEvent::getFormattedMessage).collect(joining("\n"));
    }
}
