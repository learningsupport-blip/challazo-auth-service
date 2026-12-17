package com.challazo.auth.config;

import java.util.UUID;

import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.format.FormatterRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.challazo.auth.catalog.CatalogIds;

/**
 * IDs in URLs ({@code @PathVariable UUID}, {@code @RequestParam UUID}) accept Challazo's
 * 32-character hex form as well as the hyphenated UUID, the same as request bodies. Anything else
 * fails as before, so a bad ID gets the same error it always did.
 */
@Configuration(proxyBeanMethods = false)
public class WebConfig implements WebMvcConfigurer {

    @Override
    public void addFormatters(FormatterRegistry registry) {
        registry.addConverter(String.class, UUID.class, new Converter<String, UUID>() {
            @Override
            public UUID convert(String source) {
                if (source.isBlank()) {
                    return null;
                }
                return CatalogIds.tryParse(source).orElseThrow(() ->
                        new IllegalArgumentException("Invalid UUID: " + source));
            }
        });
    }
}
