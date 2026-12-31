package org.egovframe.rte.fdl.security.bean;

import org.egovframe.rte.fdl.security.config.EgovSecurityConfig;
import org.egovframe.rte.fdl.security.secureobject.impl.SecuredObjectDAO;
import org.egovframe.rte.fdl.security.secureobject.impl.SecuredObjectServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.security.access.SecurityConfig;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.LinkedHashMap;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 권한 변경과 재적재를 한 트랜잭션에서 처리할 때 확정된 정책만 적용하는지 확인합니다. */
class ReloadTransactionTest {

    private EmbeddedDatabase database;
    private JdbcTemplate jdbc;
    private TransactionTemplate transaction;
    private EgovReloadableFilterInvocationSecurityMetadataSource source;

    @BeforeEach
    void loadAdminOnlyPolicy() {
        database = new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.HSQL).build();
        jdbc = new JdbcTemplate(database);
        jdbc.execute("CREATE TABLE url_policy (url VARCHAR(50), authority VARCHAR(50))");
        jdbc.update("INSERT INTO url_policy VALUES ('^/admin$', 'ROLE_ADMIN')");
        transaction = new TransactionTemplate(new DataSourceTransactionManager(database));

        EgovSecurityConfig config = new EgovSecurityConfig();
        SecuredObjectDAO dao = new SecuredObjectDAO(config);
        dao.setDataSource(database);
        dao.setSqlRolesAndUrl("SELECT url, authority FROM url_policy");
        SecuredObjectServiceImpl service = new SecuredObjectServiceImpl(config);
        service.setSecuredObjectDAO(dao);
        source = new EgovReloadableFilterInvocationSecurityMetadataSource(new LinkedHashMap<>());
        source.setSecuredObjectService(service);
        source.reload();
        assertPolicy("ROLE_ADMIN");
    }

    @AfterEach
    void closeDatabase() {
        database.shutdown();
    }

    @Test
    void rolledBackPolicyIsNeverApplied() {
        transaction.executeWithoutResult(status -> {
            changePolicy("ROLE_USER");
            source.reload();
            status.setRollbackOnly();
        });

        assertEquals("ROLE_ADMIN", jdbc.queryForObject("SELECT authority FROM url_policy", String.class));
        assertPolicy("ROLE_ADMIN");
    }

    @Test
    void finalPolicyIsAppliedOnlyAfterCommit() {
        transaction.executeWithoutResult(status -> {
            changePolicy("ROLE_USER");
            source.reload();
            assertPolicy("ROLE_ADMIN");
            changePolicy("ROLE_MANAGER");
        });

        assertPolicy("ROLE_MANAGER");
    }

    @Test
    void policyIsAppliedImmediatelyWithoutTransaction() {
        changePolicy("ROLE_USER");
        source.reload();

        assertPolicy("ROLE_USER");
    }

    private void changePolicy(String authority) {
        jdbc.update("UPDATE url_policy SET authority = ?", authority);
    }

    private void assertPolicy(String authority) {
        assertEquals(Set.of(new SecurityConfig(authority)), source.getAllConfigAttributes());
    }
}
