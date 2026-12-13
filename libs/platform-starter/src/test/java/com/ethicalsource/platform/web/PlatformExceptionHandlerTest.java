package com.ethicalsource.platform.web;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@SpringBootTest(properties = {
        "esp.security.issuer=http://localhost:8180/realms/esp",
        "esp.security.jwk-set-uri=http://localhost:1/unused"})
@AutoConfigureMockMvc
class PlatformExceptionHandlerTest {

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class TestApp {
        record NewSupplier(@NotBlank String name) {}

        static class BannedException extends PlatformException {
            BannedException() {
                super(HttpStatus.CONFLICT, "supplier-banned", "Supplier is banned");
            }
        }

        @RestControllerAdvice
        static class ServiceAdvice {
            @ExceptionHandler(IllegalArgumentException.class)
            ResponseEntity<String> teapot(IllegalArgumentException ex) {
                return ResponseEntity.status(HttpStatus.I_AM_A_TEAPOT).body("service");
            }
        }

        @RestController
        static class Probe {
            @GetMapping("/teapot")
            String teapot() {
                throw new IllegalArgumentException("service-handled");
            }

            @GetMapping("/probe")
            String banned() {
                throw new BannedException();
            }

            @GetMapping("/forbidden")
            String forbidden() {
                throw new ForbiddenException("nope");
            }

            @GetMapping("/missing")
            String missing() {
                throw new NotFoundException("no such supplier");
            }

            @GetMapping("/conflict")
            String conflict() {
                throw new ConflictException("illegal-state-transition", "bad transition");
            }

            @GetMapping("/boom")
            String boom() {
                throw new IllegalStateException("secret-internal-detail");
            }

            @PostMapping("/suppliers")
            String create(@Valid @RequestBody NewSupplier body) {
                return body.name();
            }
        }
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    org.springframework.core.env.Environment env;

    @Test
    void platformDefaultsAreRegisteredViaSpringFactories() {
        org.assertj.core.api.Assertions.assertThat(env.getProperty("management.tracing.sampling.probability"))
                .isEqualTo("1.0");
    }

    @Test
    void platformExceptionBecomesProblemWithTypeAndTraceId() throws Exception {
        mvc.perform(get("/probe").with(jwt()))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://errors.ethicalsource.dev/supplier-banned"))
                .andExpect(jsonPath("$.detail").value("Supplier is banned"))
                .andExpect(jsonPath("$.traceId").exists())
                .andExpect(jsonPath("$.instance").value("/probe"));
    }

    @Test
    void unexpectedExceptionIsGeneric500WithoutMessageLeak() throws Exception {
        mvc.perform(get("/boom").with(jwt()))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value(Matchers.not(Matchers.containsString("secret-internal-detail"))))
                .andExpect(jsonPath("$.type").value("https://errors.ethicalsource.dev/internal-error"))
                .andExpect(jsonPath("$.instance").value("/boom"));
    }

    @Test
    void validationErrorListsFieldErrors() throws Exception {
        mvc.perform(post("/suppliers").with(jwt()).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://errors.ethicalsource.dev/validation-failed"))
                .andExpect(jsonPath("$.errors[0].field").value("name"))
                .andExpect(jsonPath("$.traceId").exists());
    }

    @Test
    void serviceAdviceBeatsAutoConfiguredHandler() throws Exception {
        mvc.perform(get("/teapot").with(jwt())).andExpect(status().isIAmATeapot());
    }

    @Test
    void forbiddenMapsTo403() throws Exception {
        mvc.perform(get("/forbidden").with(jwt()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://errors.ethicalsource.dev/forbidden"))
                .andExpect(jsonPath("$.detail").value("nope"));
    }

    @Test
    void notFoundMapsTo404() throws Exception {
        mvc.perform(get("/missing").with(jwt()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://errors.ethicalsource.dev/not-found"));
    }

    @Test
    void conflictMapsTo409WithCallerType() throws Exception {
        mvc.perform(get("/conflict").with(jwt()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://errors.ethicalsource.dev/illegal-state-transition"));
    }
}
