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
package org.egovframe.boot.security.userdetails;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 사용자 조회 쿼리에서 컬럼에 별칭을 붙이거나 계산식을 쓰면 별칭을 이름으로 사용하는지 확인한다.
 */
class DefaultMapUserDetailsMappingAliasTest {

    @Test
    void mapsAliasedColumnsByAlias() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource("jdbc:hsqldb:mem:userAlias", "sa", "");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE TABLE MEMBERS (MBER_ID VARCHAR(20), MBER_PW VARCHAR(20), MBER_NM VARCHAR(20))");
        jdbc.update("INSERT INTO MEMBERS VALUES ('jimi', 'secret', '지미')");

        EgovUserDetails user = new DefaultMapUserDetailsMapping(dataSource,
                "SELECT MBER_ID AS USER_ID, MBER_PW AS PASSWORD, 1 AS ENABLED, MBER_NM AS USER_NAME FROM MEMBERS WHERE MBER_ID = ?")
                .execute("jimi").get(0);

        assertEquals("jimi", user.getUsername());
        assertEquals("secret", user.getPassword());
        assertEquals(Map.of("userId", "jimi", "password", "secret", "enabled", "1", "userName", "지미"), user.getEgovUserVO());
    }

}
