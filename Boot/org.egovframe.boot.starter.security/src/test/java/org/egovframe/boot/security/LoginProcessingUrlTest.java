package org.egovframe.boot.security;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/** 설정한 로그인 처리 주소에서만 인증하고 로그인 상태를 세션에 저장하는지 확인합니다. */
class LoginProcessingUrlTest {

    private final HttpClient browser = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

    @Test
    void loginIsKeptWhenProcessingUrlIsLogin() throws Exception {
        try (ConfigurableApplicationContext context = start("/login")) {
            assertEquals("/", login(context, "/login"));
            assertEquals(200, send(context, "/me", HttpRequest.newBuilder()).statusCode());
        }
    }

    @Test
    void loginIsNotProcessedOutsideConfiguredUrl() throws Exception {
        try (ConfigurableApplicationContext context = start("/loginProcess")) {
            assertNotEquals("/", login(context, "/login"), "로그인 화면 주소에서는 인증을 처리하지 않아야 합니다.");
            login(context, "/loginProcess");
            assertEquals(200, send(context, "/me", HttpRequest.newBuilder()).statusCode());
        }
    }

    private static ConfigurableApplicationContext start(String loginProcessUrl) {
        return new SpringApplicationBuilder(Application.class).run("--server.port=0", "--Globals.Auth=security",
                "--org.egovframe.security.hash=plaintext",
                "--org.egovframe.security.login-process-url=" + loginProcessUrl,
                "--org.egovframe.security.sql-roles-and-url=SELECT url, authority FROM url_policy");
    }

    private String login(ConfigurableApplicationContext context, String url) throws Exception {
        HttpResponse<Void> response = send(context, url, HttpRequest.newBuilder()
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("username=member&password=sample")));
        // 쿠키를 받기 전 첫 응답에는 주소 뒤에 ;jsessionid가 붙습니다.
        return URI.create(response.headers().firstValue("Location").orElse("")).getPath().split(";")[0];
    }

    private HttpResponse<Void> send(ConfigurableApplicationContext context, String path, HttpRequest.Builder request) throws Exception {
        String port = context.getEnvironment().getProperty("local.server.port");
        return browser.send(request.uri(URI.create("http://localhost:" + port + path)).build(), HttpResponse.BodyHandlers.discarding());
    }

    @RestController
    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    static class Application {

        @Bean
        DataSource dataSource() {
            DataSource database = new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.HSQL).build();
            JdbcTemplate jdbc = new JdbcTemplate(database);
            jdbc.execute("CREATE TABLE users (user_id VARCHAR(50), password VARCHAR(100), enabled BOOLEAN, "
                    + "user_name VARCHAR(50), birth_day DATE, ssn VARCHAR(20))");
            jdbc.execute("CREATE TABLE authorities (user_id VARCHAR(50), authority VARCHAR(50))");
            jdbc.execute("CREATE TABLE url_policy (url VARCHAR(50), authority VARCHAR(50))");
            jdbc.update("INSERT INTO users (user_id, password, enabled) VALUES ('member', 'sample', TRUE)");
            jdbc.update("INSERT INTO authorities VALUES ('member', 'ROLE_USER')");
            jdbc.update("INSERT INTO url_policy VALUES ('^/me$', 'ROLE_USER')");
            return database;
        }

        @GetMapping("/me")
        String me() {
            return "member";
        }
    }
}
