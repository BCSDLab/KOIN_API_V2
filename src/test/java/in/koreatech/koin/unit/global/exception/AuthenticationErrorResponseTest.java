package in.koreatech.koin.unit.global.exception;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import in.koreatech.koin.admin.version.controller.AdminVersionController;
import in.koreatech.koin.admin.version.service.AdminVersionService;
import in.koreatech.koin.domain.user.repository.UserRepository;
import in.koreatech.koin.global.auth.AuthArgumentResolver;
import in.koreatech.koin.global.auth.AuthContext;
import in.koreatech.koin.global.exception.GlobalExceptionHandler;

class AuthenticationErrorResponseTest {

    private final AdminVersionService adminVersionService = mock(AdminVersionService.class);
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new AdminVersionController(adminVersionService))
        .setControllerAdvice(new GlobalExceptionHandler())
        .setCustomArgumentResolvers(new AuthArgumentResolver(mock(UserRepository.class), new AuthContext()))
        .build();

    @Test
    void 인증되지_않은_JSON_요청에는_기존_인증_오류_본문을_반환한다() throws Exception {
        mockMvc.perform(get("/admin/version/shuttle_bus_timetable").accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isUnauthorized())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.code").value("UNAUTHORIZED_USER"))
            .andExpect(jsonPath("$.errorTraceId").isNotEmpty());
        verifyNoInteractions(adminVersionService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"text/html", "application/json;q=0", "invalid"})
    void JSON을_받을_수_없는_미인증_요청에는_본문_없이_401을_반환한다(String accept) throws Exception {
        mockMvc.perform(get("/admin/version/shuttle_bus_timetable").accept(accept))
            .andExpect(status().isUnauthorized())
            .andExpect(content().string(""));
        verifyNoInteractions(adminVersionService);
    }
}
