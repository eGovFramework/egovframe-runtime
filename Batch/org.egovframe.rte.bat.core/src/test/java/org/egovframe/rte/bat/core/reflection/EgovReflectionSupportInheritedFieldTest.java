package org.egovframe.rte.bat.core.reflection;

import org.egovframe.rte.bat.core.item.database.EgovJdbcBatchItemWriter;
import org.egovframe.rte.bat.core.item.database.support.EgovMethodMapItemPreparedStatementSetter;
import org.egovframe.rte.bat.core.item.file.mapping.EgovObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.batch.item.Chunk;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.lang.reflect.UndeclaredThrowableException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 공통 VO 를 상속한 VO 의 필드를 읽고 저장하는지 검증한다.
 */
class EgovReflectionSupportInheritedFieldTest {

    private static final String[] NAMES = {"registrant", "sequence", "code", "amount"};

    @Test
    void inheritedFieldsAreReadAndStoredWithTheirOwnTypes() throws Exception {
        Sale sale = mapper(NAMES).mapObject(List.of("kim", "3", "7", "500"));
        assertEquals("kim", sale.getRegistrant());
        assertEquals(3, sale.getSequence());
        // 상위 클래스의 String code 를 가린 int code 의 타입을 사용한다
        assertEquals(7, sale.getCode());
        assertEquals(500L, sale.getAmount());

        var jdbc = new JdbcTemplate(new DriverManagerDataSource("jdbc:hsqldb:mem:inherited", "sa", ""));
        try {
            jdbc.execute("CREATE TABLE SALE (REGISTRANT VARCHAR(20), SEQUENCE_NO INT, CODE INT, AMOUNT BIGINT)");
            var writer = new EgovJdbcBatchItemWriter<Sale>();
            writer.setDataSource(jdbc.getDataSource());
            writer.setSql("INSERT INTO SALE VALUES (?, ?, ?, ?)");
            writer.setParams(NAMES);
            writer.setItemPreparedStatementSetter(new EgovMethodMapItemPreparedStatementSetter<>());
            writer.afterPropertiesSet();
            writer.write(new Chunk<>(List.of(sale)));
            assertEquals(List.of("kim", 3, 7, 500L), List.copyOf(jdbc.queryForMap("SELECT * FROM SALE").values()));
        } finally {
            jdbc.execute("SHUTDOWN");
        }
    }

    @Test
    void unknownFieldIsStillReported() {
        var thrown = assertThrows(UndeclaredThrowableException.class, () -> mapper("missing"));
        assertEquals("missing", assertInstanceOf(NoSuchFieldException.class, thrown.getUndeclaredThrowable()).getMessage());
    }

    private static EgovObjectMapper<Sale> mapper(String... names) {
        var mapper = new EgovObjectMapper<Sale>();
        mapper.setType(Sale.class);
        mapper.setNames(names);
        mapper.afterPropertiesSet();
        return mapper;
    }

    public static class Registration {
        private String registrant;

        public String getRegistrant() {
            return registrant;
        }

        public void setRegistrant(String registrant) {
            this.registrant = registrant;
        }
    }

    public static class Document extends Registration {
        private int sequence;
        protected String code;

        public int getSequence() {
            return sequence;
        }

        public void setSequence(int sequence) {
            this.sequence = sequence;
        }
    }

    public static class Sale extends Document {
        private int code;
        private long amount;

        public int getCode() {
            return code;
        }

        public void setCode(int code) {
            this.code = code;
        }

        public long getAmount() {
            return amount;
        }

        public void setAmount(long amount) {
            this.amount = amount;
        }
    }
}
