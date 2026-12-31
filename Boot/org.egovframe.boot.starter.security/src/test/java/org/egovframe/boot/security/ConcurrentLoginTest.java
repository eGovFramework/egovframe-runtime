package org.egovframe.boot.security;

import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 내장 Tomcat의 실제 세션 종료 이벤트로 동시 접속 제한을 확인합니다. */
class ConcurrentLoginTest {

    private ConfigurableApplicationContext context;

    @BeforeEach
    void startServerRejectingSecondLogin() {
        context = new SpringApplicationBuilder(Application.class).run("--server.port=0", "--Globals.Auth=security",
                "--org.egovframe.security.hash=plaintext",
                "--org.egovframe.security.error-if-maximum-exceeded=true",
                "--org.egovframe.security.sql-roles-and-url=SELECT url, authority FROM url_policy");
    }

    @AfterEach
    void stopServer() {
        context.close();
    }

    @Test
    void userCanLoginAgainAfterLogout() throws Exception {
        Browser first = new Browser();
        Browser second = new Browser();
        assertTrue(first.login());
        assertFalse(second.login());

        first.get("/logout");

        assertTrue(second.login());
        assertFalse(first.login());
    }

    @Test
    void userCanLoginAgainAfterSessionExpires() throws Exception {
        Browser first = new Browser();
        Browser second = new Browser();
        assertTrue(first.login());
        assertTrue(first.get("/expire-soon"));
        Thread.sleep(1_500);
        assertFalse(first.get("/me"));

        assertTrue(second.login());
    }

    private class Browser {
        private final HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

        boolean login() throws Exception {
            send(HttpRequest.newBuilder(uri("/loginProcess")).header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString("username=member&password=sample")));
            return get("/me");
        }

        boolean get(String path) throws Exception {
            return send(HttpRequest.newBuilder(uri(path))) == 200;
        }

        private int send(HttpRequest.Builder request) throws Exception {
            return client.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
        }

        private URI uri(String path) {
            return URI.create("http://localhost:" + context.getEnvironment().getProperty("local.server.port") + path);
        }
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

        @GetMapping("/expire-soon")
        void expireSoon(HttpSession session) {
            session.setMaxInactiveInterval(1);
        }
    }
}
