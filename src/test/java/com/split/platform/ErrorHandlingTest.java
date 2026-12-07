package com.split.platform;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.context.MessageSourceAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The same error shape, in English and Arabic, for every kind of failure. */
@WebMvcTest(ErrorHandlingTest.DemoController.class)
@ImportAutoConfiguration(MessageSourceAutoConfiguration.class)
@Import({ApiLocaleResolver.class, com.split.support.PermitAllSecurityConfig.class, ErrorHandlingTest.DemoController.class})
class ErrorHandlingTest {

    /** Lives only in tests: gives us endpoints that fail in each way. */
    @RestController
    static class DemoController {

        record RegisterBody(
                @NotBlank(message = "validation.required") String email,
                @Size(min = 8, message = "validation.min-length") String password) {
        }

        @PostMapping("/demo/register")
        String register(@Valid @RequestBody RegisterBody body) {
            return "ok";
        }

        @GetMapping("/demo/page")
        String page(@RequestParam @Min(value = 1, message = "validation.min") int size) {
            return "ok";
        }

        @GetMapping("/demo/known")
        String known() {
            throw new ApiException(CommonErrorCode.NOT_FOUND);
        }

        @GetMapping("/demo/boom")
        String boom() {
            throw new IllegalStateException("secret internal detail");
        }
    }

    @Autowired
    MockMvc mockMvc;

    private static final String INVALID_BODY = "{\"email\":\"\",\"password\":\"123\"}";

    @Test
    void validationErrorsAreListedPerFieldInEnglishByDefault() throws Exception {
        mockMvc.perform(post("/demo/register").contentType(MediaType.APPLICATION_JSON).content(INVALID_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("Some fields are not valid."))
                .andExpect(jsonPath("$.fieldErrors", hasSize(2)))
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='email')].code").value("validation.required"))
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='password')].message")
                        .value("Must be at least 8 characters."));
    }

    @Test
    void sameErrorInArabicGivesSameCodeAndArabicText() throws Exception {
        mockMvc.perform(post("/demo/register").header("Accept-Language", "ar")
                        .contentType(MediaType.APPLICATION_JSON).content(INVALID_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("بعض الحقول غير صحيحة."))
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='email')].code").value("validation.required"))
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='email')].message").value("هذا الحقل مطلوب."));
    }

    @Test
    void unsupportedLanguageFallsBackToEnglish() throws Exception {
        mockMvc.perform(get("/demo/known").header("Accept-Language", "fr"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("The requested resource was not found."));
    }

    @Test
    void rejectedValueIsNeverReturned() throws Exception {
        mockMvc.perform(post("/demo/register").contentType(MediaType.APPLICATION_JSON).content(INVALID_BODY))
                .andExpect(jsonPath("$.fieldErrors[*]").value(not(containsString("123"))));
    }

    @Test
    void requestParameterValidationUsesTheSameShape() throws Exception {
        mockMvc.perform(get("/demo/page").param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("size"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("Must be at least 1."));
    }

    @Test
    void apiExceptionUsesItsCodeAndStatus() throws Exception {
        mockMvc.perform(get("/demo/known"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.fieldErrors").doesNotExist());
    }

    @Test
    void brokenJsonIsMalformedRequest() throws Exception {
        mockMvc.perform(post("/demo/register").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void unknownRouteAndWrongMethodUseTheEnvelope() throws Exception {
        mockMvc.perform(get("/demo/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mockMvc.perform(get("/demo/register"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    void unexpectedExceptionIsAGenericFiveHundredWithoutDetails() throws Exception {
        mockMvc.perform(get("/demo/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.message").value(not(containsString("secret"))));
    }

    @Test
    void requestIdIsGeneratedAndAppearsInHeaderAndBody() throws Exception {
        mockMvc.perform(get("/demo/known"))
                .andExpect(header().string("X-Request-Id", matchesPattern("[A-Za-z0-9-]{8,64}")))
                .andExpect(jsonPath("$.requestId").exists());
    }

    @Test
    void goodRequestIdFromClientIsKeptAndBadOneIsReplaced() throws Exception {
        mockMvc.perform(get("/demo/known").header("X-Request-Id", "my-trace-12345"))
                .andExpect(header().string("X-Request-Id", "my-trace-12345"))
                .andExpect(jsonPath("$.requestId").value("my-trace-12345"));
        mockMvc.perform(get("/demo/known").header("X-Request-Id", "bad id with spaces"))
                .andExpect(header().string("X-Request-Id", not("bad id with spaces")));
    }
}
