package org.egovframe.rte.bat.core.item.file;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.item.ExecutionContext;
import org.springframework.batch.item.ItemStreamException;
import org.springframework.batch.item.file.mapping.DefaultLineMapper;
import org.springframework.batch.item.file.transform.DelimitedLineTokenizer;
import org.springframework.core.io.DefaultResourceLoader;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EgovIndexFileReaderRestartTest {

    @TempDir
    Path directory;

    @Test
    void latestFileIsResolvedOnlyForANewExecution() throws Exception {
        Files.writeString(directory.resolve("sales_NDX_20261230090000.csv"), "A1\nA2\nA3\n");
        var checkpoint = commitFirstRow(0);
        Files.writeString(directory.resolve("sales_NDX_20261231090000.csv"), "B1\nB2\nB3\n");

        var resumed = open(0, new ExecutionContext(checkpoint));
        try {
            assertEquals("A2", resumed.read());
            assertEquals("A3", resumed.read());
            assertNull(resumed.read());
        } finally {
            resumed.close();
        }
        var fresh = open(0, new ExecutionContext());
        try {
            assertEquals("B1", fresh.read());
        } finally {
            fresh.close();
        }
    }

    @Test
    void previousFileCanResumeEvenWhenItsRelativeIndexNoLongerExists() throws Exception {
        Files.writeString(directory.resolve("sales_NDX_20261230090000.csv"), "A1\nA2\n");
        var later = Files.writeString(directory.resolve("sales_NDX_20261231090000.csv"), "B1\nB2\n");
        var checkpoint = commitFirstRow(-1);
        Files.delete(later);

        var resumed = open(-1, checkpoint);
        try {
            assertEquals("A2", resumed.read());
            assertNull(resumed.read());
        } finally {
            resumed.close();
        }
    }

    @Test
    void missingOriginalCannotFallBackToLatestFile() throws Exception {
        var original = Files.writeString(directory.resolve("sales_NDX_20261230090000.csv"), "A1\nA2\n");
        var checkpoint = commitFirstRow(0);
        Files.delete(original);
        Files.writeString(directory.resolve("sales_NDX_20261231090000.csv"), "B1\nB2\n");

        assertThrows(ItemStreamException.class, () -> open(0, checkpoint));
        Files.writeString(original, "A1\nA2\n");
        var resumed = open(0, checkpoint);
        try {
            assertEquals("A2", resumed.read());
        } finally {
            resumed.close();
        }
    }

    @Test
    void sameNameSizeAndTimestampCannotHideChangesToUnreadRows() throws Exception {
        String data = "A1\nA2\n" + "A3\n".repeat(4096);
        var original = Files.writeString(directory.resolve("sales_NDX_20261230090000.csv"), data);
        var timestamp = Files.getLastModifiedTime(original);
        var checkpoint = commitFirstRow(0);

        Files.writeString(original, data.substring(0, data.length() - 3) + "B3\n");
        Files.setLastModifiedTime(original, timestamp);
        assertThrows(ItemStreamException.class, () -> open(0, checkpoint));

        Files.writeString(original, data);
        var resumed = open(0, checkpoint);
        try {
            assertEquals("A2", resumed.read());
        } finally {
            resumed.close();
        }
    }

    @Test
    void filenameAndCountWithoutChecksumCannotResume() throws Exception {
        Files.writeString(directory.resolve("sales_NDX_20261230090000.csv"), "A1\nA2\n");
        var state = commitFirstRow(0);
        state.remove("EgovIndexFileReader.sha256." + directory.toUri() + "sales_NDX(0).csv");
        assertThrows(ItemStreamException.class, () -> open(0, state));
    }

    @Test
    void positionAloneCannotIdentifyTheOriginalFile() throws Exception {
        Files.writeString(directory.resolve("sales_NDX_20261231090000.csv"), "B1\nB2\n");
        var legacy = new ExecutionContext();
        legacy.putInt("FlatFileItemReader.read.count", 1);
        assertThrows(ItemStreamException.class, () -> open(0, legacy));
    }

    private ExecutionContext commitFirstRow(int index) throws Exception {
        var state = new ExecutionContext();
        var reader = open(index, state);
        try {
            assertEquals("A1", reader.read());
            reader.update(state);
            return state;
        } finally {
            reader.close();
        }
    }

    private EgovIndexFileReader<String> open(int index, ExecutionContext state) {
        var step = new StepExecution("importSales", new JobExecution(1L));
        step.setExecutionContext(state);
        var reader = new EgovIndexFileReader<String>();
        reader.setResourceLoader(new DefaultResourceLoader());
        reader.setIndexResource(directory.toUri() + "sales_NDX(" + index + ").csv");
        var mapper = new DefaultLineMapper<String>();
        mapper.setLineTokenizer(new DelimitedLineTokenizer());
        mapper.setFieldSetMapper(fields -> fields.readString(0));
        reader.setLineMapper(mapper);
        reader.beforeStep(step);
        reader.open(state);
        return reader;
    }
}
