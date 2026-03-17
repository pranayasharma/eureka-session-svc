package com.eureka.session.interceptor;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final AuditLoggingInterceptor auditLoggingInterceptor;
    private final OrgAuthInterceptor      orgAuthInterceptor;

    public WebConfig(AuditLoggingInterceptor auditLoggingInterceptor,
                     OrgAuthInterceptor orgAuthInterceptor) {
        this.auditLoggingInterceptor = auditLoggingInterceptor;
        this.orgAuthInterceptor      = orgAuthInterceptor;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
                .allowedOrigins("http://localhost:5173", "http://localhost:3000", "http://localhost:3001")
                .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
                .allowedHeaders("*");
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(orgAuthInterceptor)
                .excludePathPatterns("/health");      // org-path vs JWT check runs first
        registry.addInterceptor(auditLoggingInterceptor);
    }
}
