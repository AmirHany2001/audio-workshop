package com.split.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.split.storage.StorageService;
import com.split.support.PostgresTestConfig;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class AccessLogAndHealthTest {

    @Autowired
    MockMvc mvc;
    @MockitoSpyBean
    StorageService storage;

    private ListAppender<ILoggingEvent> appender;
    private Logger access;

    @BeforeEach
    void capture() {
        access = (Logger) LoggerFactory.getLogger("access");
        access.setLevel(Level.DEBUG);
        appender = new ListAppender<>();
        appender.start();
        access.addAppender(appender);
    }

    @AfterEach
    void release() {
        access.detachAppender(appender);
        access.setLevel(null);
    }

    private List<ILoggingEvent> lines() {
        return List.copyOf(appender.list);
    }

    @Test
    void oneLineWithTheTemplateNotTheRealIdAndNoQueryString() throws Exception {
        UUID id = UUID.randomUUID();

        mvc.perform(get("/api/v1/clips/" + id + "?token=SHOULD-NOT-APPEAR")).andExpect(status().isUnauthorized());

        assertThat(lines()).hasSize(1);
        String line = lines().get(0).getFormattedMessage();
        assertThat(line).contains("method=GET", "status=401", "durationMs=").doesNotContain(id.toString())
                .doesNotContain("SHOULD-NOT-APPEAR");
        assertThat(lines().get(0).getLevel()).isEqualTo(Level.INFO);
    }

    @Test
    void theHealthCheckIsLoggedAtDebugOnly() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());

        assertThat(lines()).hasSize(1);
        assertThat(lines().get(0).getLevel()).isEqualTo(Level.DEBUG);
        assertThat(lines().get(0).getFormattedMessage()).contains("path=/actuator/health");
    }

    @Test
    void theRequestIdIsOnTheLine() throws Exception {
        mvc.perform(get("/actuator/health").header("X-Request-Id", "abcdef12-test-id")).andExpect(status().isOk());

        assertThat(lines().get(0).getMDCPropertyMap()).containsEntry("requestId", "abcdef12-test-id");
    }

    @Test
    void theMainHealthIsUp() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void theDependenciesGroupShowsFfmpegAndStorageWithoutDetails() throws Exception {
        mvc.perform(get("/actuator/health/dependencies")).andExpect(status().isOk())
                .andExpect(jsonPath("$.components.storage.status").value("UP"))
                .andExpect(jsonPath("$.components.ffmpeg.status").exists())
                .andExpect(jsonPath("$.components.storage.details").doesNotExist());
    }

    @Test
    void aBrokenStorageIsDegradedInTheGroupButTheMainHealthStaysUp() throws Exception {
        org.mockito.Mockito.doThrow(new com.split.storage.StorageException("bucket down", null)).when(storage)
                .exists(org.mockito.ArgumentMatchers.anyString());
        // the indicator remembers an answer for 60 seconds: forget it
        Object indicator = context.getBean("storage");
        org.springframework.test.util.ReflectionTestUtils.setField(indicator, "cached", null);

        mvc.perform(get("/actuator/health/dependencies")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DEGRADED"))
                .andExpect(jsonPath("$.components.storage.status").value("DEGRADED"));
        mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
    }

    @Autowired
    org.springframework.context.ApplicationContext context;

    private Object ctxBean(String name) {
        return context.getBean(name);
    }
}
