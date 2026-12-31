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
package org.egovframe.boot.access;

import org.egovframe.boot.access.bean.AuthorityResourceMetadata;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

class EgovAccessDataSourceTest {

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner().withPropertyValues(
            "Globals.Auth=session",
            "org.egovframe.access.global-authen=session",
            "org.egovframe.access.request-matcher-type=ant",
            "org.egovframe.access.login-url=/login",
            "org.egovframe.access.access-denied-url=/denied",
            "org.egovframe.access.sql-authority-user=SELECT USER_ID AS userid, AUTHORITY AS authority FROM AUTHORITY_USER",
            "org.egovframe.access.sql-role-and-url=SELECT AUTHORITY AS authority, URL AS url FROM ROLE_AND_URL");

    @Test
    void keepsBootJdbcAutoConfiguration() {
        runner.withUserConfiguration(PreparedDatabase.class).run(context -> assertThat(context).hasNotFailed()
                .hasSingleBean(JdbcTemplate.class)
                .hasSingleBean(PlatformTransactionManager.class));
    }

    @Test
    void loadsAuthoritiesAfterSqlInitialization() {
        runner.withUserConfiguration(Application.class)
                .withPropertyValues("spring.sql.init.schema-locations=classpath:access.sql")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(AuthorityResourceMetadata.getAuthorityList()).singleElement()
                            .satisfies(row -> assertThat(row.values()).containsExactlyInAnyOrder("reader", "ROLE_READ"));
                    assertThat(AuthorityResourceMetadata.getResourceMap()).singleElement()
                            .satisfies(row -> assertThat(row.values()).containsExactlyInAnyOrder("ROLE_READ", "/records/**"));
                });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    static class Application {
    }

    /** 권한 테이블이 이미 있는 데이터베이스 */
    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    static class PreparedDatabase {

        @Bean
        DataSource dataSource() {
            return new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.HSQL)
                    .addScript("access.sql").build();
        }

    }

}
