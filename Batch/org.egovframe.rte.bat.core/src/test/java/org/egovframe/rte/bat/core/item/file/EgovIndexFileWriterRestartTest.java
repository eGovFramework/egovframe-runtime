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
package org.egovframe.rte.bat.core.item.file;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.item.Chunk;
import org.springframework.batch.item.ExecutionContext;
import org.springframework.batch.item.ItemStreamException;
import org.springframework.batch.item.file.transform.PassThroughLineAggregator;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EgovIndexFileWriterRestartTest {

    private static final String NEWER = "sales_NDX_20991231000000.csv";

    @TempDir
    Path directory;

    @Test
    void restartOfTheLatestFileIgnoresANewerFile() throws Exception {
        restartAfterANewerFileArrives("(0)", NEWER);
    }

    @Test
    void restartOfANewFileIgnoresANewerFile() throws Exception {
        restartAfterANewerFileArrives("(+1)", "sales_NDX_20991231000001.csv");
    }

    private void restartAfterANewerFileArrives(String index, String nextOutput) throws Exception {
        Files.writeString(directory.resolve("sales_NDX_20261101000000.csv"), "old\n");
        var state = new ExecutionContext();
        String output = stopAfterFirstCommit(index, state);
        Files.writeString(directory.resolve(NEWER), "other1\nother2\nother3\n");
        long files = countFiles();

        write(index, state, "B");

        assertEquals(List.of("A", "B"), Files.readAllLines(directory.resolve(output)));
        assertEquals(List.of("other1", "other2", "other3"), Files.readAllLines(directory.resolve(NEWER)));
        assertEquals(files, countFiles());
        assertEquals(nextOutput, write(index, new ExecutionContext(), "C"));
    }

    @Test
    void restartKeepsTheInitialFilename() throws Exception {
        var state = new ExecutionContext();
        String output = stopAfterFirstCommit("(+1)", state);
        // 초기 파일명은 현재 시각으로 만들므로 저장한 이름과 겹치지 않도록 바꿉니다.
        String original = "sales_NDX_20261101000000.csv";
        Files.move(directory.resolve(output), directory.resolve(original));
        state.putString("EgovIndexFileWriter.output." + directory + "/sales_NDX(+1).csv", original);

        assertEquals(original, write("(+1)", state, "B"));
        assertEquals(List.of("A", "B"), Files.readAllLines(directory.resolve(original)));
        assertEquals(1, countFiles());
    }

    @Test
    void failureBeforeTheFirstCommitReusesTheSameOutput() throws Exception {
        var state = new ExecutionContext();
        var writer = open("(+1)", state);
        writer.update(state);
        writer.write(Chunk.of("uncommitted"));
        writer.close();

        String output = write("(+1)", state, "A");

        assertEquals(List.of("A"), Files.readAllLines(directory.resolve(output)));
        assertEquals(1, countFiles());
    }

    @Test
    void missingLatestFileCannotFallBackToAnotherFile() throws Exception {
        restartWithoutTheOriginalOutput("(0)");
    }

    @Test
    void missingNewFileCannotFallBackToAnotherFile() throws Exception {
        restartWithoutTheOriginalOutput("(+1)");
    }

    private void restartWithoutTheOriginalOutput(String index) throws Exception {
        Files.writeString(directory.resolve("sales_NDX_20261101000000.csv"), "old\n");
        var state = new ExecutionContext();
        Files.delete(directory.resolve(stopAfterFirstCommit(index, state)));
        Files.writeString(directory.resolve(NEWER), "other\n");
        long files = countFiles();

        assertThrows(ItemStreamException.class, () -> open(index, state));
        assertEquals("other\n", Files.readString(directory.resolve(NEWER)));
        assertEquals(files, countFiles());
    }

    @Test
    void positionAloneCannotIdentifyTheOriginalOutput() throws Exception {
        Files.writeString(directory.resolve(NEWER), "other\n");
        var legacy = new ExecutionContext();
        legacy.putLong("FlatFileItemWriter.current.count", 2);
        legacy.putLong("FlatFileItemWriter.written", 1);

        assertThrows(ItemStreamException.class, () -> open("(0)", legacy));
        assertEquals("other\n", Files.readString(directory.resolve(NEWER)));
    }

    private String stopAfterFirstCommit(String index, ExecutionContext state) throws Exception {
        var writer = open(index, state);
        writer.write(Chunk.of("A"));
        writer.update(state);
        writer.write(Chunk.of("uncommitted"));
        writer.close();
        return writer.getResource().getFilename();
    }

    private String write(String index, ExecutionContext state, String item) throws Exception {
        var writer = open(index, state);
        writer.write(Chunk.of(item));
        writer.update(state);
        writer.close();
        return writer.getResource().getFilename();
    }

    private EgovIndexFileWriter<String> open(String index, ExecutionContext state) throws Exception {
        var step = new StepExecution("exportSales", new JobExecution(1L));
        step.setExecutionContext(state);
        var writer = new EgovIndexFileWriter<String>();
        writer.setLineAggregator(new PassThroughLineAggregator<>());
        writer.setIndexResource(directory + "/sales_NDX" + index + ".csv");
        writer.beforeStep(step);
        writer.open(state);
        return writer;
    }

    private long countFiles() throws Exception {
        try (Stream<Path> files = Files.list(directory)) {
            return files.count();
        }
    }

}
