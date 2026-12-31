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
package org.egovframe.boot.access.interceptor;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 브라우저가 세션 쿠키 없이 보내는 CORS 사전 요청과 이어지는 실제 요청의 판정을 확인한다. */
class EgovAccessInterceptorCorsTest {

    private static final String ALLOWED_ORIGIN = "https://front.example.com";

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withUserConfiguration(Application.class)
            .withPropertyValues(
                    "Globals.Auth=session",
                    "org.egovframe.access.global-authen=session",
                    "org.egovframe.access.request-matcher-type=ant",
                    "org.egovframe.access.login-url=/login",
                    "org.egovframe.access.access-denied-url=/denied",
                    "org.egovframe.access.sql-authority-user=SELECT 'editor' AS userid, 'ROLE_EDIT' AS authority FROM (VALUES(0))",
                    "org.egovframe.access.sql-role-and-url=SELECT 'ROLE_EDIT' AS authority, '/records/**' AS url FROM (VALUES(0))");

    @Test
    void answersPreflightWithoutSession() {
        run(mvc -> mvc.perform(preflight("/records/1", ALLOWED_ORIGIN))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", ALLOWED_ORIGIN))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true")));
    }

    @Test
    void rejectsPreflightThatCorsConfigurationDoesNotAllow() {
        run(mvc -> {
            mvc.perform(preflight("/records/1", "https://other.example.com")).andExpect(status().isForbidden());
            // CORS 를 허용하지 않은 컨트롤러는 사전 요청으로도 실행되지 않음
            mvc.perform(preflight("/internal", ALLOWED_ORIGIN)).andExpect(status().isForbidden())
                    .andExpect(content().string("Invalid CORS request"));
        });
    }

    @Test
    void stillChecksActualRequests() {
        run(mvc -> {
            MockHttpSession session = new MockHttpSession();
            session.setAttribute("loginVO", "editor");
            session.setAttribute("accessUser", "editor");

            mvc.perform(put("/records/1").header("Origin", ALLOWED_ORIGIN)).andExpect(redirectedUrl("/login"));
            mvc.perform(put("/records/1").header("Origin", ALLOWED_ORIGIN).session(session))
                    .andExpect(status().isOk()).andExpect(content().string("saved"));
            mvc.perform(put("/drafts/1").header("Origin", ALLOWED_ORIGIN).session(session)).andExpect(redirectedUrl("/denied"));
            // 사전 요청 헤더가 없는 OPTIONS 는 컨트롤러까지 전달되므로 계속 검사
            mvc.perform(options("/internal")).andExpect(redirectedUrl("/login"));
            mvc.perform(options("/internal").header("Origin", ALLOWED_ORIGIN)).andExpect(redirectedUrl("/login"));
        });
    }

    private static MockHttpServletRequestBuilder preflight(String path, String origin) {
        return options(path).header("Origin", origin).header("Access-Control-Request-Method", "PUT");
    }

    private void run(Check check) {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            check.accept(MockMvcBuilders.webAppContextSetup(context).build());
        });
    }

    private interface Check {
        void accept(MockMvc mvc) throws Exception;
    }

    @EnableAutoConfiguration
    @RestController
    static class Application {

        @CrossOrigin(origins = ALLOWED_ORIGIN, allowCredentials = "true", methods = RequestMethod.PUT)
        @PutMapping({"/records/{id}", "/drafts/{id}"})
        String save() {
            return "saved";
        }

        @RequestMapping(path = "/internal", method = {RequestMethod.PUT, RequestMethod.OPTIONS})
        String internal() {
            return "internal";
        }
    }
}
