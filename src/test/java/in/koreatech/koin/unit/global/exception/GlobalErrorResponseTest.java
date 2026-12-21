package in.koreatech.koin.unit.global.exception;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import in.koreatech.koin.domain.timetable.exception.TimetableNotFoundException;
import in.koreatech.koin.global.auth.exception.AuthorizationException;
import in.koreatech.koin.global.code.ApiResponseCode;
import in.koreatech.koin.global.exception.CustomException;
import in.koreatech.koin.global.exception.GlobalExceptionHandler;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

class GlobalErrorResponseTest {

    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new ErrorController())
        .setControllerAdvice(new GlobalExceptionHandler())
        .addDispatcherServletCustomizer(servlet -> servlet.setThrowExceptionIfNoHandlerFound(true))
        .build();

    @ParameterizedTest
    @CsvSource({
        "/forbidden, 403",
        "/custom-missing, 404",
        "/legacy-missing, 404",
        "/unmapped, 404",
        "/required, 400",
        "/validation, 405"
    })
    void JSON을_받을_수_없는_요청에는_각_예외의_상태만_반환한다(String path, int expectedStatus) throws Exception {
        mockMvc.perform(get(path).accept(MediaType.TEXT_HTML))
            .andExpect(status().is(expectedStatus))
            .andExpect(content().string(""));
    }

    @ParameterizedTest
    @CsvSource({
        "/forbidden, 403, ''",
        "/custom-missing, 404, NOT_FOUND_USER",
        "/legacy-missing, 404, ''",
        "/unmapped, 404, NO_HANDLER_FOUND"
    })
    void JSON을_받을_수_있는_요청에는_기존_오류_응답을_반환한다(
        String path,
        int expectedStatus,
        String expectedCode
    ) throws Exception {
        mockMvc.perform(get(path).accept(MediaType.APPLICATION_JSON))
            .andExpect(status().is(expectedStatus))
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.code").value(expectedCode))
            .andExpect(jsonPath("$.message").isNotEmpty())
            .andExpect(jsonPath("$.errorTraceId").isNotEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"text/html", "application/json;q=0, */*;q=1", "application/json;Q=invalid"})
    void JSON을_받을_수_없는_검증_오류는_본문_없는_400을_반환한다(String accept) throws Exception {
        mockMvc.perform(post("/validation")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(accept)
                .content("{}"))
            .andExpect(status().isBadRequest())
            .andExpect(content().string(""));
    }

    @Test
    void JSON_검증_오류는_기존_필드별_오류를_반환한다() throws Exception {
        mockMvc.perform(post("/validation")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST_BODY"))
            .andExpect(jsonPath("$.fieldErrors[0].field").value("name"))
            .andExpect(jsonPath("$.fieldErrors[0].constraint").value("NotBlank"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"text/html", "application/json"})
    void 지원하지_않는_HTTP_메서드_오류는_Allow_헤더를_보존한다(String accept) throws Exception {
        mockMvc.perform(get("/validation").accept(accept))
            .andExpect(status().isMethodNotAllowed())
            .andExpect(header().string(HttpHeaders.ALLOW, "POST"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"text/html", "application/json"})
    void 지원하지_않는_요청_형식_오류는_Accept_헤더를_보존한다(String accept) throws Exception {
        mockMvc.perform(post("/validation")
                .contentType(MediaType.TEXT_PLAIN)
                .accept(accept)
                .content("invalid body"))
            .andExpect(status().isUnsupportedMediaType())
            .andExpect(header().string(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE));
    }

    @RestController
    static class ErrorController {

        @GetMapping("/forbidden")
        void forbidden() {
            throw AuthorizationException.withDetail("forbidden");
        }

        @GetMapping("/custom-missing")
        void customMissing() {
            throw CustomException.of(ApiResponseCode.NOT_FOUND_USER);
        }

        @GetMapping("/legacy-missing")
        void legacyMissing() {
            throw TimetableNotFoundException.withDetail("missing");
        }

        @GetMapping("/required")
        void required(@RequestParam int id) {
        }

        @PostMapping(value = "/validation", consumes = MediaType.APPLICATION_JSON_VALUE)
        void validate(@Valid @RequestBody ValidationRequest request) {
        }
    }

    record ValidationRequest(@NotBlank String name) {
    }
}
