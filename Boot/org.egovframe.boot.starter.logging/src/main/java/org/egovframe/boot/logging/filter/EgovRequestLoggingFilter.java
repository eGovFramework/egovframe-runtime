/*
 * Copyright 2009-2026 MOIS(Ministry of the Interior and Safety).
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.egovframe.boot.logging.filter;

import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 요청(method, URI, 응답 상태, 처리 시간)을 {@code org.egovframe.boot.logging.access} 로거로 기록한다.
 * 비동기 요청은 응답이 완료된 뒤 기록한다.
 *
 * @author 유지보수
 * @version 5.1
 * <pre>
 * 개정이력(Modification Information)
 *
 * 수정일       수정자    수정내용
 * ------------------------------------------------------------
 * 2026.08.24   유지보수  최초 생성
 * </pre>
 * @since 2026.08.24
 */
public class EgovRequestLoggingFilter extends OncePerRequestFilter {

    private static final Logger ACCESS_LOG = LoggerFactory.getLogger("org.egovframe.boot.logging.access");

    private final AntPathMatcher pathMatcher = new AntPathMatcher();
    private final List<String> excludePatterns;

    public EgovRequestLoggingFilter(String excludePatterns) {
        this.excludePatterns = new ArrayList<>();
        if (StringUtils.hasText(excludePatterns)) {
            for (String pattern : excludePatterns.split(",")) {
                if (StringUtils.hasText(pattern)) {
                    this.excludePatterns.add(pattern.trim());
                }
            }
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        for (String pattern : excludePatterns) {
            if (pathMatcher.match(pattern, uri)) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        long startTime = System.currentTimeMillis();
        String method = sanitize(request.getMethod());
        String uri = sanitize(request.getRequestURI());
        boolean failed = true;
        try {
            filterChain.doFilter(request, response);
            failed = false;
        } finally {
            if (request.isAsyncStarted()) {
                request.getAsyncContext().addListener(
                        new AsyncLoggingListener(method, uri, response, startTime, MDC.getCopyOfContextMap(), new AtomicBoolean()));
            } else {
                // 처리되지 않은 예외는 필터를 벗어난 뒤 컨테이너가 500 으로 응답하므로 아직 상태에 반영되지 않음
                int status = failed && !response.isCommitted()
                        ? HttpServletResponse.SC_INTERNAL_SERVER_ERROR : response.getStatus();
                log(method, uri, status, startTime);
            }
        }
    }

    private static void log(String method, String uri, int status, long startTime) {
        ACCESS_LOG.info("{} {} - status={} time={}ms", method, uri, status, System.currentTimeMillis() - startTime);
    }

    /** 로그 위조(CWE-117) 방지를 위해 CR/LF 를 치환한다. */
    private static String sanitize(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        StringBuilder sanitized = null;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\r' || c == '\n') {
                if (sanitized == null) {
                    sanitized = new StringBuilder(value.substring(0, i));
                }
                sanitized.append('_');
            } else if (sanitized != null) {
                sanitized.append(c);
            }
        }
        return sanitized == null ? value : sanitized.toString();
    }

    /** 비동기 응답이 완료되면 요청을 받은 스레드의 MDC 로 한 번 기록한다. */
    private record AsyncLoggingListener(String method, String uri, HttpServletResponse response, long startTime,
                                        Map<String, String> requestMdc, AtomicBoolean logged) implements AsyncListener {

        @Override
        public void onComplete(AsyncEvent event) {
            // Tomcat 은 시간 초과를 처리할 때 onComplete 를 두 번 호출할 수 있음
            if (!logged.compareAndSet(false, true)) {
                return;
            }
            Map<String, String> previousMdc = MDC.getCopyOfContextMap();
            restoreMdc(requestMdc);
            try {
                log(method, uri, response.getStatus(), startTime);
            } finally {
                restoreMdc(previousMdc);
            }
        }

        @Override
        public void onStartAsync(AsyncEvent event) {
            // 재디스패치 중 비동기 처리를 다시 시작하면 컨테이너가 기존 리스너를 비우므로 다시 등록
            event.getAsyncContext().addListener(this);
        }

        @Override
        public void onTimeout(AsyncEvent event) {
            // onComplete 에서 최종 상태로 기록
        }

        @Override
        public void onError(AsyncEvent event) {
            // onComplete 에서 최종 상태로 기록
        }

        private static void restoreMdc(Map<String, String> context) {
            if (context == null) {
                MDC.clear();
            } else {
                MDC.setContextMap(context);
            }
        }
    }

}
