package com.hms.config;

import java.time.Clock;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;

@Configuration
public class WebConfig {

    /** One clock for the whole app, so tests can fix the time. */
    @Bean
    Clock clock() {
        return Clock.systemDefaultZone();
    }

    @Bean
    FilterRegistrationBean<RateLimitFilter> rateLimitFilter(AppProperties props) {
        FilterRegistrationBean<RateLimitFilter> bean = new FilterRegistrationBean<>(new RateLimitFilter(props.rateLimit()));
        bean.addUrlPatterns("/api/*", "/fhir/*");
        bean.setOrder(Integer.MIN_VALUE + 10);
        return bean;
    }

    @Bean
    OpenAPI openApi() {
        String scheme = "bearerAuth";
        return new OpenAPI()
            .info(new Info()
                .title("Hospital Management System API")
                .version("1.0.0")
                .description("""
                    Modern HMS: patients, appointments, wards (ADT), clinical safety (NEWS2, allergy and \
                    interaction checks), lab with critical values, blood bank, pharmacy, billing, ambulance, \
                    audit log and FHIR R4. Sign in with POST /api/v1/auth/token, then click Authorize.""")
                .contact(new Contact().name("Aditya Tripathi").url("https://www.linkedin.com/in/aditya12t"))
                .license(new License().name("MIT").url("https://opensource.org/license/mit")))
            .components(new Components().addSecuritySchemes(scheme,
                new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
            .addSecurityItem(new SecurityRequirement().addList(scheme));
    }
}
