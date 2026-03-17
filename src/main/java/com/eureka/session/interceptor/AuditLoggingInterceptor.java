package com.eureka.session.interceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.util.Map;

@Component
public class AuditLoggingInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger("eureka.api");

    @Override
    @SuppressWarnings("unchecked")
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        Map<String, String> pathVars = (Map<String, String>) request.getAttribute(
                HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);

        String teamId    = pathVars != null ? pathVars.getOrDefault("teamId", "-")    : "-";
        String projectId = pathVars != null ? pathVars.getOrDefault("projectId", "-") : "-";

        log.info("REQUEST method={} path={} team={} project={}",
                request.getMethod(), request.getRequestURI(), teamId, projectId);

        return true;
    }
}
