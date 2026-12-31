package org.egovframe.rte.bat.core.item.composite.reader;

import org.hsqldb.jdbc.JDBCDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.item.ExecutionContext;
import org.springframework.batch.item.ItemStreamException;
import org.springframework.batch.item.ItemStreamReader;
import org.springframework.batch.item.database.JdbcCursorItemReader;
import org.springframework.batch.item.database.JdbcPagingItemReader;
import org.springframework.batch.item.database.Order;
import org.springframework.batch.item.database.support.HsqlPagingQueryProvider;
import org.springframework.batch.item.file.FlatFileItemReader;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.InputStreamResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EgovCompositeReaderCloseTest {

    private static JDBCDataSource dataSource() {
        var db = new JDBCDataSource();
        db.setUrl("jdbc:hsqldb:mem:compositeclose");
        db.setUser("sa");
        return db;
    }

    @Test
    void cursorRestartsAtLastUpdateAfterCloseFailure() throws Exception {
        var db = dataSource();
        var first = new JdbcCursorItemReader<Integer>() {
            private boolean fail = true;

            @Override
            public void close() {
                super.close();
                if (fail) {
                    fail = false;
                    throw new ItemStreamException("cursor");
                }
            }
        };
        var second = new JdbcCursorItemReader<Integer>();
        first.setName("first");
        second.setName("second");
        for (var cursor : List.of(first, second)) {
            cursor.setDataSource(db);
            cursor.setSql("VALUES (1), (2), (3)");
            cursor.setRowMapper((rs, row) -> rs.getInt(1));
            cursor.afterPropertiesSet();
        }
        var reader = new EgovCompositeCursorReader<Integer>();
        reader.setItemReaderList(List.of(first, second));
        reader.setReturnType("DATA");
        reader.setItemsMapper(items -> (Integer) items[1]);
        assertRestart(reader);
    }

    @Test
    void pagingRestartsAtLastUpdateAfterCloseFailure() throws Exception {
        var db = dataSource();
        var query = new HsqlPagingQueryProvider();
        query.setSelectClause("id");
        query.setFromClause("(VALUES (1), (2), (3)) AS t(id)");
        query.setSortKeys(Map.of("id", Order.ASCENDING));
        var first = new JdbcPagingItemReader<Integer>() {
            private boolean fail = true;

            @Override
            public void close() {
                super.close();
                if (fail) {
                    fail = false;
                    throw new ItemStreamException("paging");
                }
            }
        };
        var second = new JdbcPagingItemReader<Integer>();
        first.setName("first");
        second.setName("second");
        for (var page : List.of(first, second)) {
            page.setDataSource(db);
            page.setQueryProvider(query);
            page.setPageSize(2);
            page.setRowMapper((rs, row) -> rs.getInt(1));
            page.afterPropertiesSet();
        }
        var reader = new EgovCompositePagingReader<Integer>();
        reader.setItemReaderList(List.of(first, second));
        reader.setReturnType("DATA");
        reader.setItemsMapper(items -> (Integer) items[1]);
        assertRestart(reader);
    }

    private static void assertRestart(ItemStreamReader<Integer> reader) throws Exception {
        var checkpoint = new ExecutionContext();
        reader.open(checkpoint);
        assertEquals(1, reader.read());
        reader.update(checkpoint);
        assertEquals(2, reader.read());
        assertThrows(ItemStreamException.class, reader::close);

        reader.open(checkpoint);
        try {
            assertEquals(2, reader.read());
            assertEquals(3, reader.read());
            assertNull(reader.read());
        } finally {
            reader.close();
        }
    }

    @Test
    void fileReaderClosesLastFileAndRetainsBothFailures(@TempDir Path dir) throws Exception {
        var first = new ItemStreamException("first");
        var second = new IllegalStateException("second");
        Path file = Files.writeString(dir.resolve("last.txt"), "a\nb");
        try (var input = Files.newInputStream(file)) {
            var last = new FlatFileItemReader<String>();
            last.setResource(new InputStreamResource(input));
            last.setLineMapper((line, number) -> line);
            var reader = new EgovCompositeFileReader<String>();
            reader.setItemReaderList(List.of(failingFile(first), failingFile(second), last));
            reader.open(new ExecutionContext());
            assertEquals("a", last.read());

            var failure = assertThrows(ItemStreamException.class, reader::close);
            assertSame(first, failure);
            assertArrayEquals(new Throwable[] {second}, failure.getSuppressed());
            assertThrows(IOException.class, input::read);
        }
    }

    private static FlatFileItemReader<String> failingFile(RuntimeException failure) {
        var file = new FlatFileItemReader<String>() {
            @Override
            public void close() {
                super.close();
                throw failure;
            }
        };
        file.setResource(new ByteArrayResource(new byte[] {'a'}));
        file.setLineMapper((line, number) -> line);
        return file;
    }
}
