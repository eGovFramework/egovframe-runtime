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
import jakarta.servlet.AsyncContext;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.async.DeferredResult;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** 내장 서버에서 클라이언트가 받은 응답과 요청 로그가 일치하는지 확인한다. */
class EgovRequestLoggingFilterServerTest {

    private static final long DELAY = 300;
    private static final Pattern MESSAGE = Pattern.compile("GET (\\S+) - status=(\\d+) time=(\\d+)ms");
    private static final BlockingQueue<ILoggingEvent> EVENTS = new LinkedBlockingQueue<>();
    private static final AppenderBase<ILoggingEvent> APPENDER = new AppenderBase<>() {
        @Override
        protected void append(ILoggingEvent event) {
            event.prepareForDeferredProcessing();
            EVENTS.add(event);
        }
    };

    private static ServletWebServerApplicationContext context;

    @BeforeAll
    static void start() {
        context = (ServletWebServerApplicationContext) SpringApplication.run(App.class,
                "--server.address=127.0.0.1", "--server.port=0", "--org.egovframe.logging.trace.enabled=true");
        APPENDER.start();
        accessLogger().addAppender(APPENDER);
    }

    @AfterAll
    static void stop() {
        accessLogger().detachAppender(APPENDER);
        context.close();
    }

    @Test
    void logsServerErrorForUnhandledException() throws Exception {
        assertLogged("/fail", 500, 0);
    }

    @Test
    void logsAsyncSuccessAfterCompletion() throws Exception {
        ILoggingEvent event = assertLogged("/async", 200, DELAY);

        assertThat(event.getMDCPropertyMap().get("traceId")).isEqualTo(App.traceId);
    }

    @Test
    void logsAsyncFailure() throws Exception {
        assertLogged("/async-fail", 500, DELAY);
    }

    @Test
    void logsAsyncTimeout() throws Exception {
        assertLogged("/async-timeout", 503, DELAY);
    }

    @Test
    void logsStreamingResponseAfterCompletion() throws Exception {
        assertLogged("/sse", 200, DELAY);
    }

    @Test
    void logsOnceWhenAsyncIsRestartedWithoutSpringMvc() throws Exception {
        assertLogged("/servlet-async", 202, DELAY);
    }

    private static ILoggingEvent assertLogged(String path, int status, long minimumTime) throws Exception {
        EVENTS.clear();
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + context.getWebServer().getPort() + path)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(status);

        ILoggingEvent event = EVENTS.poll(5, TimeUnit.SECONDS);
        assertThat(event).isNotNull();
        Matcher message = MESSAGE.matcher(event.getFormattedMessage());
        assertThat(message.matches()).isTrue();
        assertThat(message.group(1)).isEqualTo(path);
        assertThat(message.group(2)).isEqualTo(String.valueOf(status));
        // 타이머 해상도 오차 허용
        assertThat(Long.parseLong(message.group(3))).isGreaterThanOrEqualTo(minimumTime * 2 / 3);
        assertThat(EVENTS.poll(100, TimeUnit.MILLISECONDS)).isNull();
        return event;
    }

    private static Logger accessLogger() {
        return (Logger) LoggerFactory.getLogger("org.egovframe.boot.logging.access");
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @RestController
    static class App {

        static volatile String traceId;

        @GetMapping("/fail")
        String fail() {
            throw new IllegalStateException("expected");
        }

        @GetMapping("/async")
        Callable<String> async() {
            traceId = MDC.get("traceId");
            return () -> {
                Thread.sleep(DELAY);
                return "done";
            };
        }

        @GetMapping("/async-fail")
        Callable<String> asyncFail() {
            return () -> {
                Thread.sleep(DELAY);
                throw new IllegalStateException("expected");
            };
        }

        @GetMapping("/async-timeout")
        DeferredResult<String> asyncTimeout() {
            return new DeferredResult<>(DELAY);
        }

        @GetMapping("/sse")
        SseEmitter sse() {
            SseEmitter emitter = new SseEmitter();
            new Thread(() -> {
                try {
                    emitter.send("first");
                    Thread.sleep(DELAY);
                    emitter.send("last");
                    emitter.complete();
                } catch (Exception e) {
                    emitter.completeWithError(e);
                }
            }).start();
            return emitter;
        }

        /** 첫 디스패치에서 비동기 처리를 다시 시작한 뒤 재디스패치 없이 응답을 끝낸다. */
        @GetMapping("/servlet-async")
        void servletAsync(HttpServletRequest request) {
            boolean restarted = request.getAttribute("restarted") != null;
            request.setAttribute("restarted", true);
            AsyncContext async = request.startAsync();
            async.start(() -> {
                try {
                    Thread.sleep(DELAY / 2);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                if (restarted) {
                    ((jakarta.servlet.http.HttpServletResponse) async.getResponse()).setStatus(202);
                    async.complete();
                } else {
                    async.dispatch();
                }
            });
        }
    }
}
