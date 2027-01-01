package org.egovframe.rte.bat.core.item.database;

import org.egovframe.rte.bat.core.item.database.support.EgovMethodMapItemPreparedStatementSetter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.item.Chunk;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 래퍼 타입과 날짜 타입 필드를 실제 DB 에 저장하고 다시 읽어 검증한다.
 */
class EgovJdbcBatchItemWriterFieldTypeTest {

    private static final String[] PARAMS = {"count", "amount", "rate", "ratio", "grade", "level", "paid", "createdAt", "modifiedAt", "dueDate", "closedAt"};

    private JdbcTemplate jdbc;

    @BeforeEach
    void createTable() {
        jdbc = new JdbcTemplate(new DriverManagerDataSource("jdbc:hsqldb:mem:fieldtypes", "sa", ""));
        jdbc.execute("CREATE TABLE RECEIPT (count int, amount bigint, rate double, ratio double, grade smallint, level smallint, paid boolean, createdAt timestamp, modifiedAt timestamp, dueDate date, closedAt timestamp)");
    }

    @AfterEach
    void shutdown() {
        jdbc.execute("SHUTDOWN");
    }

    @Test
    void valuesAndNullsAreStoredInTheSameChunk() throws Exception {
        var moment = LocalDateTime.of(2026, 12, 31, 10, 20, 30, 123_000_000);
        var empty = new Receipt(null, null, null, null, null, null, null, null, null, null, null);
        var filled = new Receipt(7, 3_000_000_000L, 1.5, 2.5f, (short) 3, (byte) 4, true,
                new Date(Timestamp.valueOf(moment).getTime()), Timestamp.valueOf(moment), moment.toLocalDate(), moment);

        write(empty, filled, empty);

        assertEquals(Arrays.asList(null, 3_000_000_000L, null), column("amount", Long.class));
        assertEquals(Arrays.asList(null, 7, null), column("count", Integer.class));
        assertEquals(Arrays.asList(null, 1.5, null), column("rate", Double.class));
        assertEquals(Arrays.asList(null, 2.5, null), column("ratio", Double.class));
        assertEquals(Arrays.asList(null, 3, null), column("grade", Integer.class));
        assertEquals(Arrays.asList(null, 4, null), column("level", Integer.class));
        assertEquals(Arrays.asList(null, true, null), column("paid", Boolean.class));
        for (String name : List.of("createdAt", "modifiedAt", "closedAt")) {
            assertEquals(Arrays.asList(null, moment, null), column(name, LocalDateTime.class), name);
        }
        assertEquals(Arrays.asList(null, moment.toLocalDate(), null), column("dueDate", LocalDate.class));
    }

    @Test
    void sqlDateInDateFieldIsStillStoredAsDate() throws Exception {
        var day = LocalDate.of(2026, 12, 31);
        write(new Receipt(null, null, null, null, null, null, null, java.sql.Date.valueOf(day), null, null, null));
        assertEquals(List.of(day.atStartOfDay()), column("createdAt", LocalDateTime.class));
    }

    /** PostgreSQL·MariaDB·Oracle 드라이버는 BIGINT 로 받은 큰 값을 오류 없이 자르므로 드라이버에 전달하는 값을 확인한다. */
    @Test
    void bigIntegerIsNotBoundAsBigint() throws Exception {
        var calls = new ArrayList<String>();
        var statement = (PreparedStatement) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{PreparedStatement.class},
                (proxy, method, args) -> {
                    calls.add(method.getName() + Arrays.toString(args));
                    return null;
                });
        var setter = new EgovMethodMapItemPreparedStatementSetter<Account>();
        var getters = Map.of("total", Account.class.getMethod("getTotal"));

        setter.setValues(new Account(BigInteger.TWO.pow(70)), statement, new String[]{"total"}, new String[]{"BigInteger"}, getters);
        setter.setValues(new Account(null), statement, new String[]{"total"}, new String[]{"BigInteger"}, getters);

        assertEquals(List.of("setBigDecimal[1, 1180591620717411303424]", "setBigDecimal[1, null]"), calls);
    }

    private void write(Receipt... receipts) throws Exception {
        var writer = new EgovJdbcBatchItemWriter<Receipt>();
        writer.setDataSource(jdbc.getDataSource());
        writer.setSql("INSERT INTO RECEIPT VALUES (" + String.join(", ", Collections.nCopies(PARAMS.length, "?")) + ")");
        writer.setParams(PARAMS);
        writer.setItemPreparedStatementSetter(new EgovMethodMapItemPreparedStatementSetter<>());
        writer.afterPropertiesSet();
        writer.write(new Chunk<>(List.of(receipts)));
    }

    private <V> List<V> column(String name, Class<V> type) {
        return jdbc.query("SELECT " + name + " FROM RECEIPT", (rs, row) -> rs.getObject(1, type));
    }

    public static class Account {
        private final BigInteger total;

        Account(BigInteger total) {
            this.total = total;
        }

        public BigInteger getTotal() {
            return total;
        }
    }

    public static class Receipt {
        private final Integer count;
        private final Long amount;
        private final Double rate;
        private final Float ratio;
        private final Short grade;
        private final Byte level;
        private final Boolean paid;
        private final Date createdAt;
        private final Timestamp modifiedAt;
        private final LocalDate dueDate;
        private final LocalDateTime closedAt;

        Receipt(Integer count, Long amount, Double rate, Float ratio,
                Short grade, Byte level, Boolean paid, Date createdAt,
                Timestamp modifiedAt, LocalDate dueDate, LocalDateTime closedAt) {
            this.count = count;
            this.amount = amount;
            this.rate = rate;
            this.ratio = ratio;
            this.grade = grade;
            this.level = level;
            this.paid = paid;
            this.createdAt = createdAt;
            this.modifiedAt = modifiedAt;
            this.dueDate = dueDate;
            this.closedAt = closedAt;
        }

        public Integer getCount() {
            return count;
        }

        public Long getAmount() {
            return amount;
        }

        public Double getRate() {
            return rate;
        }

        public Float getRatio() {
            return ratio;
        }

        public Short getGrade() {
            return grade;
        }

        public Byte getLevel() {
            return level;
        }

        public Boolean getPaid() {
            return paid;
        }

        public Date getCreatedAt() {
            return createdAt;
        }

        public Timestamp getModifiedAt() {
            return modifiedAt;
        }

        public LocalDate getDueDate() {
            return dueDate;
        }

        public LocalDateTime getClosedAt() {
            return closedAt;
        }
    }
}
