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
package org.egovframe.boot.access.bean;

import org.egovframe.boot.access.service.EgovAccessService;
import org.egovframe.boot.access.service.impl.EgovAccessDao;
import org.egovframe.boot.access.service.impl.EgovAccessServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 트랜잭션과 동시 재적재에서 마지막으로 확정된 사용자 권한과 URL 롤만 적용하는지 확인합니다. */
class ReloadTransactionTest {

    private EmbeddedDatabase database;
    private JdbcTemplate jdbc;
    private TransactionTemplate transaction;
    private EgovAccessDao dao;
    private EgovAccessServiceImpl service;
    private AuthorityResourceMetadata metadata;

    @BeforeEach
    void loadUserPolicy() throws Exception {
        database = new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.HSQL).build();
        jdbc = new JdbcTemplate(database);
        jdbc.execute("CREATE TABLE user_authority (userid VARCHAR(20), authority VARCHAR(20))");
        jdbc.execute("CREATE TABLE url_role (url VARCHAR(20), authority VARCHAR(20))");
        jdbc.update("INSERT INTO user_authority VALUES ('member', 'ROLE_USER')");
        jdbc.update("INSERT INTO url_role VALUES ('/admin.do', 'ROLE_ADMIN')");
        transaction = new TransactionTemplate(new DataSourceTransactionManager(database));

        dao = new EgovAccessDao();
        dao.setDataSource(database);
        dao.setAuthorityUserQuery("SELECT userid, authority FROM user_authority");
        dao.setRoleAndUrlQuery("SELECT url, authority FROM url_role");
        service = new EgovAccessServiceImpl();
        service.setEgovAccessDao(dao);
        metadata = new AuthorityResourceMetadata(new ArrayList<>(), new ArrayList<>());
        metadata.setEgovAccessService(service);
        metadata.reload();
        assertPolicy("ROLE_USER", "ROLE_ADMIN");
    }

    @AfterEach
    void resetPolicy() {
        new AuthorityResourceMetadata(new ArrayList<>(), new ArrayList<>());
        database.shutdown();
    }

    @Test
    void rolledBackPolicyIsNeverApplied() {
        transaction.executeWithoutResult(status -> {
            changePolicy("ROLE_ADMIN", "ROLE_USER");
            reload();
            status.setRollbackOnly();
        });

        assertEquals("ROLE_USER", jdbc.queryForObject("SELECT authority FROM user_authority", String.class));
        assertPolicy("ROLE_USER", "ROLE_ADMIN");
    }

    @Test
    void finalPolicyIsAppliedOnlyAfterCommit() {
        transaction.executeWithoutResult(status -> {
            changePolicy("ROLE_ADMIN", "ROLE_USER");
            reload();
            assertPolicy("ROLE_USER", "ROLE_ADMIN");
            changePolicy("ROLE_MANAGER", "ROLE_MANAGER");
        });

        assertPolicy("ROLE_MANAGER", "ROLE_MANAGER");
    }

    @Test
    void policyIsAppliedImmediatelyWithoutTransaction() {
        changePolicy("ROLE_MANAGER", "ROLE_MANAGER");
        reload();

        assertPolicy("ROLE_MANAGER", "ROLE_MANAGER");
    }

    @Test
    void failedQueryKeepsWholePreviousPolicy() {
        changePolicy("ROLE_ADMIN", "ROLE_ADMIN");
        dao.setRoleAndUrlQuery("SELECT url, authority FROM missing_table");

        assertThrows(BadSqlGrammarException.class, metadata::reload);
        assertPolicy("ROLE_USER", "ROLE_ADMIN");
    }

    @Test
    void failedReloadAfterCommitKeepsPreviousPolicyWithoutFailingCaller() {
        dao.setRoleAndUrlQuery("SELECT url, authority FROM missing_table");

        transaction.executeWithoutResult(status -> {
            changePolicy("ROLE_ADMIN", "ROLE_ADMIN");
            reload();
        });

        assertEquals("ROLE_ADMIN", jdbc.queryForObject("SELECT authority FROM user_authority", String.class));
        assertPolicy("ROLE_USER", "ROLE_ADMIN");
    }

    @Test
    void olderReloadDoesNotReplaceNewerPolicy() throws Exception {
        CountDownLatch oldPolicyRead = new CountDownLatch(1);
        CountDownLatch newPolicyApplied = new CountDownLatch(1);
        FutureTask<Void> slowReload = new FutureTask<>((Callable<Void>) () -> {
            metadata.reload();
            return null;
        });
        Thread slowThread = new Thread(slowReload);
        metadata.setEgovAccessService(new EgovAccessService() {
            @Override
            public List<Map<String, Object>> getAuthorityUser() throws Exception {
                return service.getAuthorityUser();
            }

            @Override
            public List<Map<String, Object>> getRoleAndUrl() throws Exception {
                List<Map<String, Object>> roles = service.getRoleAndUrl();
                if (Thread.currentThread() == slowThread) {
                    oldPolicyRead.countDown();
                    newPolicyApplied.await(10, TimeUnit.SECONDS);
                }
                return roles;
            }
        });
        // 관리자 권한을 회수하기 전의 값을 읽은 재적재가 회수 뒤에 끝나는 순서를 만듭니다.
        changePolicy("ROLE_ADMIN", "ROLE_ADMIN");

        slowThread.start();
        assertTrue(oldPolicyRead.await(10, TimeUnit.SECONDS));
        changePolicy("ROLE_USER", "ROLE_MANAGER");
        reload();
        assertPolicy("ROLE_USER", "ROLE_MANAGER");
        newPolicyApplied.countDown();
        slowReload.get(10, TimeUnit.SECONDS);

        assertPolicy("ROLE_USER", "ROLE_MANAGER");
    }

    private void reload() {
        try {
            metadata.reload();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private void changePolicy(String userAuthority, String urlAuthority) {
        jdbc.update("UPDATE user_authority SET authority = ?", userAuthority);
        jdbc.update("UPDATE url_role SET authority = ?", urlAuthority);
    }

    private static void assertPolicy(String userAuthority, String urlAuthority) {
        assertEquals(List.of(userAuthority), authorities(AuthorityResourceMetadata.getAuthorityList()), "사용자 권한");
        assertEquals(List.of(urlAuthority), authorities(AuthorityResourceMetadata.getResourceMap()), "URL 롤");
    }

    private static List<Object> authorities(List<Map<String, Object>> rows) {
        return rows.stream().map(row -> row.get("authority")).toList();
    }

}
