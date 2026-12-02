package com.hawkins.gallery.observability;

import com.hawkins.gallery.config.SecurityConfig;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.core.env.MapPropertySource;
import java.util.Base64;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ActuatorSecurityTest {
    @Configuration
    @EnableWebSecurity
    @EnableWebMvc
    @Import({SecurityConfig.class, Endpoints.class})
    static class Config {}

    @RestController
    static class Endpoints {
        @GetMapping({"/actuator/health", "/actuator/metrics", "/actuator/prometheus", "/"})
        String endpoint() { return "ok"; }
    }

    @Test
    void healthAndPrometheusArePublicMetricsRequireBasicAndApplicationRetainsFormLogin() throws Exception {
        try (var context = new AnnotationConfigWebApplicationContext()) {
            context.setServletContext(new MockServletContext());
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test",
                    Map.of("app.security.admin-username", "admin", "app.security.admin-password", "test-password")));
            context.register(Config.class);
            context.refresh();
            var mvc = MockMvcBuilders.webAppContextSetup(context)
                    .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
            mvc.perform(get("/actuator/health")).andExpect(status().isOk());
            mvc.perform(get("/actuator/metrics")).andExpect(status().isUnauthorized());
            mvc.perform(get("/actuator/prometheus")).andExpect(status().isOk());
            String auth = "Basic " + Base64.getEncoder().encodeToString(
                    "admin:test-password".getBytes(StandardCharsets.UTF_8));
            mvc.perform(get("/actuator/metrics").header("Authorization", auth)).andExpect(status().isOk());
            mvc.perform(get("/")).andExpect(status().is3xxRedirection());
        }
    }
}
