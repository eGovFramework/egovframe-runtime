package org.egovframe.rte.fdl.access.interceptor;

import org.egovframe.rte.fdl.access.config.EgovAccessConfiguration;
import org.egovframe.rte.fdl.access.config.EgovAccessTestConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.PropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import javax.sql.DataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 브라우저가 세션 쿠키 없이 보내는 CORS 사전 요청과 이어지는 실제 요청의 접근 판정 테스트
 */
@SpringJUnitWebConfig(EgovAccessInterceptorCorsTest.Application.class)
class EgovAccessInterceptorCorsTest {

    private static final String ALLOWED_ORIGIN = "https://front.example.com";
    private static final String LOGIN_URL = "/uat/uia/egovLoginUsr.do";

    private MockMvc mvc;

    @BeforeEach
    void setUp(WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    void answersPreflightWithoutSession() throws Exception {
        MockHttpServletResponse response = perform(preflight("/sample/save.do", ALLOWED_ORIGIN));

        assertEquals(200, response.getStatus());
        assertEquals(ALLOWED_ORIGIN, response.getHeader("Access-Control-Allow-Origin"));
        assertEquals("true", response.getHeader("Access-Control-Allow-Credentials"));
    }

    @Test
    void rejectsPreflightThatCorsConfigurationDoesNotAllow() throws Exception {
        assertEquals(403, perform(preflight("/sample/save.do", "https://other.example.com")).getStatus());

        // CORS를 허용하지 않은 컨트롤러는 사전 요청으로 실행되거나 출처가 허용되지 않아야 합니다.
        MockHttpServletResponse response = perform(preflight("/sample/internal.do", ALLOWED_ORIGIN));
        assertNull(response.getHeader("Access-Control-Allow-Origin"));
        assertNotEquals("internal", response.getContentAsString());
    }

    @Test
    void stillChecksActualRequests() throws Exception {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("loginVO", "user");
        session.setAttribute("accessUser", "user");

        assertEquals(LOGIN_URL, perform(put("/sample/save.do").header("Origin", ALLOWED_ORIGIN)).getRedirectedUrl());
        assertEquals("saved", perform(put("/sample/save.do").header("Origin", ALLOWED_ORIGIN).session(session))
                .getContentAsString());
        assertEquals(LOGIN_URL + "?auth_error=1",
                perform(put("/sample/remove.do").header("Origin", ALLOWED_ORIGIN).session(session)).getRedirectedUrl());

        // 사전 요청 헤더가 없는 OPTIONS는 컨트롤러까지 전달되므로 계속 검사해야 합니다.
        assertEquals(LOGIN_URL, perform(options("/sample/internal.do")).getRedirectedUrl());
        assertEquals(LOGIN_URL, perform(options("/sample/internal.do").header("Origin", ALLOWED_ORIGIN)).getRedirectedUrl());
    }

    private MockHttpServletResponse perform(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse();
    }

    private static MockHttpServletRequestBuilder preflight(String path, String origin) {
        return options(path).header("Origin", origin).header("Access-Control-Request-Method", "PUT");
    }

    @Configuration
    @EnableWebMvc
    @PropertySource("classpath:egovframework/egovProps/globals.properties")
    @Import({EgovAccessConfiguration.class, EgovAccessTestConfig.class, SampleController.class})
    static class Application {

        @Bean
        DataSource dataSource() {
            DataSource dataSource = new EmbeddedDatabaseBuilder()
                    .setType(EmbeddedDatabaseType.HSQL)
                    .generateUniqueName(true)
                    .addScript("classpath:META-INF/testdata/testdb.sql")
                    .build();
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            jdbc.update("INSERT INTO ROLES VALUES('role-save', 'save a sample', '/sample/save.do', 'url', '8')");
            jdbc.update("INSERT INTO AUTHROLES VALUES('ROLE_USER', 'role-save')");
            return dataSource;
        }
    }

    @RestController
    static class SampleController {

        @CrossOrigin(origins = ALLOWED_ORIGIN, allowCredentials = "true", methods = RequestMethod.PUT)
        @PutMapping({"/sample/save.do", "/sample/remove.do"})
        String save() {
            return "saved";
        }

        @RequestMapping(path = "/sample/internal.do", method = {RequestMethod.PUT, RequestMethod.OPTIONS})
        String internal() {
            return "internal";
        }
    }

}
