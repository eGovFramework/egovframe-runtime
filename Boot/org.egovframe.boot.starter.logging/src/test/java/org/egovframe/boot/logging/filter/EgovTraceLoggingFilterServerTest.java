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

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import jakarta.servlet.DispatcherType;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.filter.ServerHttpObservationFilter;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 내장 서버에서 애플리케이션 로그와 요청 로그의 추적 ID 가 같은지 확인한다. */
class EgovTraceLoggingFilterServerTest {

    @Test
    void usesObservationSpanForApplicationAndAccessLogs() throws Exception {
        assertThat(request("/ids", App.class, ObservationConfiguration.class)).isEqualTo("actual-trace,actual-span");
    }

    @Test
    void usesObservationSpanAfterAsyncDispatch() throws Exception {
        assertThat(request("/async", App.class, ObservationConfiguration.class)).isEqualTo("actual-trace,actual-span");
    }

    @Test
    void keepsGeneratedTraceIdAfterAsyncDispatch() throws Exception {
        assertThat(request("/async", App.class)).matches("[0-9a-f]{32},null");
    }

    /** 응답 본문은 컨트롤러가 본 MDC 값이며 요청 로그의 MDC 와 같아야 한다. */
    private static String request(String path, Class<?>... sources) throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger("org.egovframe.boot.logging.access");
        BlockingQueue<ILoggingEvent> events = new LinkedBlockingQueue<>();
        AppenderBase<ILoggingEvent> appender = new AppenderBase<>() {
            @Override
            protected void append(ILoggingEvent event) {
                event.prepareForDeferredProcessing();
                events.add(event);
            }
        };
        appender.start();
        try (ServletWebServerApplicationContext context = (ServletWebServerApplicationContext) SpringApplication.run(sources, new String[]{
                "--server.address=127.0.0.1", "--server.port=0", "--org.egovframe.logging.trace.enabled=true",
                "--org.egovframe.logging.trace.trace-id-key=appTraceId", "--org.egovframe.logging.trace.span-id-key=appSpanId"})) {
            // 기동 중 로깅 설정이 초기화되므로 기동 후 등록
            logger.addAppender(appender);
            HttpResponse<String> response = HttpClient.newHttpClient().send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + context.getWebServer().getPort() + path)).build(),
                    HttpResponse.BodyHandlers.ofString());
            ILoggingEvent event = events.poll(5, TimeUnit.SECONDS);
            assertThat(event).isNotNull();
            assertThat(event.getMDCPropertyMap().get("appTraceId") + "," + event.getMDCPropertyMap().get("appSpanId"))
                    .isEqualTo(response.body());
            return response.body();
        } finally {
            logger.detachAppender(appender);
        }
    }

    private static String ids() {
        return MDC.get("appTraceId") + "," + MDC.get("appSpanId");
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @RestController
    static class App {

        @GetMapping("/ids")
        String current() {
            return ids();
        }

        @GetMapping("/async")
        Callable<String> async() {
            return () -> {
                throw new IllegalStateException("expected");
            };
        }

        /** 비동기 예외는 재디스패치된 스레드에서 처리된다. */
        @ExceptionHandler(IllegalStateException.class)
        String handle() {
            return ids();
        }
    }

    /** Spring Boot 의 WebMvcObservationAutoConfiguration 과 같은 순서로 관측 필터를 등록한다. */
    @Configuration(proxyBeanMethods = false)
    static class ObservationConfiguration {

        @Bean
        ObservationRegistry observationRegistry() {
            ObservationRegistry registry = ObservationRegistry.create();
            registry.observationConfig().observationHandler(context -> true);
            return registry;
        }

        @Bean
        FilterRegistrationBean<ServerHttpObservationFilter> observationFilter(ObservationRegistry registry) {
            FilterRegistrationBean<ServerHttpObservationFilter> registration =
                    new FilterRegistrationBean<>(new ServerHttpObservationFilter(registry));
            registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
            registration.setDispatcherTypes(DispatcherType.REQUEST, DispatcherType.ASYNC);
            return registration;
        }

        /** 관측 범위 안에서만 현재 Span 을 돌려준다. */
        @Bean
        Tracer tracer(ObservationRegistry registry) {
            TraceContext traceContext = mock(TraceContext.class);
            when(traceContext.traceId()).thenReturn("actual-trace");
            when(traceContext.spanId()).thenReturn("actual-span");
            Span span = mock(Span.class);
            when(span.context()).thenReturn(traceContext);
            Tracer tracer = mock(Tracer.class);
            when(tracer.currentSpan()).thenAnswer(invocation -> registry.getCurrentObservation() == null ? null : span);
            return tracer;
        }
    }
}
