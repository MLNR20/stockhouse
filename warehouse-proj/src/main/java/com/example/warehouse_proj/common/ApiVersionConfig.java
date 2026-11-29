package com.example.warehouse_proj.common;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.HandlerTypePredicate;
import org.springframework.web.servlet.config.annotation.PathMatchConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Every API route is served under a version: a controller declares "/orders" and clients call "/api/v1/orders".
 * A change that would break existing clients belongs under a new prefix.
 */
@Configuration
public class ApiVersionConfig implements WebMvcConfigurer {

    public static final String PREFIX = "/api/v1";

    @Override
    public void configurePathMatch(PathMatchConfigurer configurer) {
        configurer.addPathPrefix(PREFIX, HandlerTypePredicate.forBasePackage("com.example.warehouse_proj"));
    }
}
