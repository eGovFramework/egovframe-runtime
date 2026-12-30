package org.egovframe.boot.security.secureobject.impl;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.security.access.SecurityConfig;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SecuredObjectDAOTest {

    @ParameterizedTest
    @ValueSource(strings = {"regex", "ciRegex", "ant"})
    void interleavedRowsKeepRoleGroupsInFirstMatchOrder(String matcherType) {
        var database = new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.HSQL).build();
        try {
            var dao = new SecuredObjectDAO();
            dao.setDataSource(database);
            dao.setSqlRolesAndUrl("""
                    SELECT RTRIM(pattern) AS url, RTRIM(role_name) AS authority FROM (VALUES
                        (1, '^/a$', 'ROLE_USER'),
                        (2, '^/b$', 'ROLE_OTHER'),
                        (3, '^/a$', 'ROLE_ADMIN')
                    ) AS policy(position_id, pattern, role_name) ORDER BY position_id
                    """);

            var rules = dao.getRolesAndUrl(matcherType);
            assertEquals(List.of(List.of(new SecurityConfig("ROLE_USER"), new SecurityConfig("ROLE_ADMIN")),
                    List.of(new SecurityConfig("ROLE_OTHER"))), List.copyOf(rules.values()));
        } finally {
            database.shutdown();
        }
    }
}
