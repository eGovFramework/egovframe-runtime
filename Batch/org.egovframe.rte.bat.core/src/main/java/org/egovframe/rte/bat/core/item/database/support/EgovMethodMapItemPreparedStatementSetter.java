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
package org.egovframe.rte.bat.core.item.database.support;

import org.egovframe.rte.bat.core.reflection.EgovReflectionSupport;
import org.springframework.jdbc.core.StatementCreatorUtils;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Map;

/**
 * EgovMethodMapItemPreparedStatementSetter EgovItemPreparedStatementSetter를
 * 상속받아 param이 키값이고 Method가 Value인 Map을 통해 PreparedStatementSetter에 설정함.
 *
 * @author 배치실행개발팀
 * @version 1.0
 * <pre>
 * 개정이력(Modification Information)
 *
 * 수정일		수정자				수정내용
 * ----------------------------------------------
 * 2012.07.20	배치실행개발팀		최초 생성
 * 2012.07.30	배치실행개발팀		상속구조 수정
 * </pre>
 * @since 2012.07.20
 */
public class EgovMethodMapItemPreparedStatementSetter<T> extends EgovItemPreparedStatementSetter<T> {

    // 무상태 호출(invokeGettterMethod)이므로 행마다 생성하지 않고 재사용
    private final EgovReflectionSupport<T> reflector = new EgovReflectionSupport<T>();

    /**
     * params 만큼 돌면서 sqlType별로 PreparedStatement에 자동셋팅시킴
     */
    @Override
    public void setValues(T item, PreparedStatement ps, String[] params, String[] sqlTypes, Map<String, Method> methodMap) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            try {
                Object value = reflector.invokeGettterMethod(item, params[i], methodMap);
                if (sqlTypes[i].equals("String")) {
                    ps.setString(i + 1, (String) value);
                } else if (sqlTypes[i].equals("int")) {
                    ps.setInt(i + 1, (Integer) value);
                } else if (sqlTypes[i].equals("double")) {
                    ps.setDouble(i + 1, (Double) value);
                } else if (sqlTypes[i].equals("Date") && (value == null || value instanceof Date)) {
                    ps.setDate(i + 1, (Date) value);
                } else if (sqlTypes[i].equals("byte")) {
                    ps.setByte(i + 1, (Byte) value);
                } else if (sqlTypes[i].equals("short")) {
                    ps.setShort(i + 1, (Short) value);
                } else if (sqlTypes[i].equals("boolean")) {
                    ps.setBoolean(i + 1, (Boolean) value);
                } else if (sqlTypes[i].equals("long")) {
                    ps.setLong(i + 1, (Long) value);
                } else if (sqlTypes[i].equals("float") || (sqlTypes[i].equals("Float") && value != null)) {
                    ps.setFloat(i + 1, (Float) value);
                } else if (sqlTypes[i].equals("BigDecimal")) {
                    ps.setBigDecimal(i + 1, (BigDecimal) value);
                } else if (sqlTypes[i].equals("BigInteger")) {
                    // BIGINT 로 설정하면 long 범위를 넘는 값을 일부 드라이버가 오류 없이 잘라 저장한다
                    ps.setBigDecimal(i + 1, value == null ? null : new BigDecimal((BigInteger) value));
                } else if (sqlTypes[i].equals("byte[]")) {
                    ps.setBytes(i + 1, (byte[]) value);
                } else {
                    // 래퍼 타입, java.util.Date, java.time 등은 getter 의 반환 타입에 맞춰 설정한다(null 포함)
                    int sqlType = StatementCreatorUtils.javaTypeToSqlParameterType(methodMap.get(params[i]).getReturnType());
                    StatementCreatorUtils.setParameterValue(ps, i + 1, sqlType, value);
                }
            } catch (IllegalArgumentException e) {
                ReflectionUtils.handleReflectionException(e);
            }
        }
    }

}
