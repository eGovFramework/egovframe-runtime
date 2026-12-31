package org.egovframe.rte.fdl.security.config;

import jakarta.servlet.Filter;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** 설정한 로그인 처리 주소에서만 인증하고 로그인 상태를 세션에 저장하는지 확인합니다. */
class LoginProcessingUrlTest {

    private final MockHttpSession session = new MockHttpSession();

    @Test
    void loginIsKeptWhenProcessingUrlIsLogin() throws Exception {
        try (ConfigurableApplicationContext context = start("/login")) {
            assertEquals("/main", login(context, "/login"));
            assertReached(context, "/me");
        }
    }

    @Test
    void loginIsNotProcessedOutsideConfiguredUrl() throws Exception {
        try (ConfigurableApplicationContext context = start("/loginProcess")) {
            assertNull(login(context, "/login"), "로그인 화면 주소에서는 인증을 처리하지 않아야 합니다.");
            assertEquals("/main", login(context, "/loginProcess"));
            assertReached(context, "/me");
        }
    }

    /** 업그레이드 가이드처럼 애플리케이션이 필터 Bean을 꺼내 직접 호출하는 방식을 유지합니다. */
    @Test
    void filterBeanCanStillBeCalledDirectly() throws Exception {
        try (ConfigurableApplicationContext context = start("/loginProcess")) {
            MockHttpServletRequest request = request("POST", "/login");
            request.setParameter("username", "member");
            request.setParameter("password", "sample");
            MockHttpServletResponse response = new MockHttpServletResponse();
            context.getBean(UsernamePasswordAuthenticationFilter.class).doFilter(request, response, new MockFilterChain());
            assertEquals("/", response.getRedirectedUrl());
        }
    }

    private String login(ConfigurableApplicationContext context, String url) throws Exception {
        MockHttpServletRequest request = request("POST", url);
        request.setParameter("username", "member");
        request.setParameter("password", "sample");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter(context).doFilter(request, response, new MockFilterChain());
        return response.getRedirectedUrl();
    }

    private void assertReached(ConfigurableApplicationContext context, String url) throws Exception {
        MockFilterChain chain = new MockFilterChain();
        filter(context).doFilter(request("GET", url), new MockHttpServletResponse(), chain);
        assertNotNull(chain.getRequest(), "로그인한 세션으로 보호된 주소에 접근할 수 있어야 합니다.");
    }

    private MockHttpServletRequest request(String method, String url) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, url);
        request.setServletPath(url);
        request.setSession(session);
        return request;
    }

    private static Filter filter(ConfigurableApplicationContext context) {
        return context.getBean("springSecurityFilterChain", Filter.class);
    }

    private static ConfigurableApplicationContext start(String loginProcessUrl) {
        EmbeddedDatabase database = new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.HSQL).build();
        JdbcTemplate jdbc = new JdbcTemplate(database);
        jdbc.execute("CREATE TABLE users (user_id VARCHAR(50), password VARCHAR(100), enabled BOOLEAN)");
        jdbc.execute("CREATE TABLE authorities (user_id VARCHAR(50), authority VARCHAR(50))");
        jdbc.execute("CREATE TABLE url_policy (url VARCHAR(50), authority VARCHAR(50))");
        jdbc.update("INSERT INTO users VALUES ('member', 'sample', TRUE)");
        jdbc.update("INSERT INTO authorities VALUES ('member', 'ROLE_USER')");
        jdbc.update("INSERT INTO url_policy VALUES ('^/me$', 'ROLE_USER')");

        EgovSecurityConfig config = new EgovSecurityConfig();
        config.setLoginUrl("/login");
        config.setLoginProcessUrl(loginProcessUrl);
        config.setLoginFailureUrl("/loginFailure");
        config.setLogoutUrl("/logout");
        config.setLogoutSuccessUrl("/login");
        config.setDefaultTargetUrl("/main");
        config.setDataSource("dataSource");
        config.setHash("plaintext");
        config.setRequestMatcherType("regex");
        config.setJdbcUsersByUsernameQuery("SELECT user_id, password, enabled, '' AS user_name, '' AS birth_day, '' AS ssn FROM users WHERE user_id = ?");
        config.setJdbcAuthoritiesByUsernameQuery("SELECT user_id, authority FROM authorities WHERE user_id = ?");
        config.setSqlRolesAndUrl("SELECT url, authority FROM url_policy");

        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.registerBean("dataSource", EmbeddedDatabase.class, () -> database);
        context.register(EgovSecurityConfiguration.class);
        context.registerBean("testSecurityConfig", EgovSecurityConfig.class, () -> config, definition -> definition.setPrimary(true));
        context.refresh();
        return context;
    }
}
