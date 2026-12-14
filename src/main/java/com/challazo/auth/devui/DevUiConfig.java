package com.challazo.auth.devui;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * A plain HTML test UI at /dev-ui/, for trying the API by hand. Local profile only: the files
 * live in classpath:/dev-ui/ (not /static), so without this config nothing serves them and
 * /dev-ui/** falls under the normal API security (401 without a token, 404 with one).
 */
@Configuration
@Profile("local")
public class DevUiConfig implements WebMvcConfigurer {

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/dev-ui/**").addResourceLocations("classpath:/dev-ui/");
    }

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addRedirectViewController("/dev-ui", "/dev-ui/");
        registry.addViewController("/dev-ui/").setViewName("forward:/dev-ui/index.html");
    }

    /** The UI's own files are public; the API calls it makes go through the normal chain. */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    SecurityFilterChain devUiFilterChain(HttpSecurity http) throws Exception {
        http
                .securityMatcher("/dev-ui", "/dev-ui/**")
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        return http.build();
    }
}
