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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.item.Chunk;
import org.springframework.batch.item.ExecutionContext;
import org.springframework.batch.item.file.transform.PassThroughLineAggregator;
import org.springframework.core.io.DefaultResourceLoader;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EgovIndexFileExtensionTest {

    @TempDir
    Path directory;

    @BeforeEach
    void createFiles() throws Exception {
        create("sales_NDX_20261101000000.csv");
        create("sales_NDX_20261102000000.txt");
        create("sales_NDX_20261103000000.csv");
        create("sales_NDX_20261104000000.csv.bak");
    }

    @Test
    void readerCountsOnlyTheConfiguredExtension() {
        assertEquals("sales_NDX_20261103000000.csv", input("(0).csv"));
        assertEquals("sales_NDX_20261101000000.csv", input("(-1).csv"));
        assertEquals("sales_NDX_20261102000000.txt", input("(0).txt"));
        assertEquals("sales_NDX_20261104000000.csv.bak", input("(0).csv.bak"));
        assertThrows(RuntimeException.class, () -> input("(-2).csv"));
        assertThrows(RuntimeException.class, () -> input("(0).xml"));
    }

    @Test
    void writerDoesNotOverwriteAnotherExtension() throws Exception {
        var writer = writer("(0).csv");
        writer.setLineAggregator(new PassThroughLineAggregator<>());
        writer.open(new ExecutionContext());
        writer.write(Chunk.of("new"));
        writer.close();

        assertEquals("new", Files.readString(directory.resolve("sales_NDX_20261103000000.csv")).strip());
        assertEquals("original", Files.readString(directory.resolve("sales_NDX_20261104000000.csv.bak")));
    }

    @Test
    void newOutputUsesTheConfiguredExtension() throws Exception {
        assertEquals("sales_NDX_20261103000001.csv", output("(+1).csv"));
        assertEquals("sales_NDX_20261102000001.txt", output("(+1).txt"));
        assertTrue(output("(+1).xml").matches("sales_NDX_\\d{14}\\.xml"));
    }

    @Test
    void omittedExtensionStillUsesEveryFile() throws Exception {
        assertEquals("sales_NDX_20261104000000.csv.bak", input("(0)"));
        assertEquals("sales_NDX_20261102000000.txt", input("(-2)"));
        assertEquals("sales_NDX_20261104000001.csv.bak", output("(+1)"));
    }

    @Test
    void malformedIndexIsStillRejected() throws Exception {
        create("sales_NDX_20261105.csv");
        assertThrows(RuntimeException.class, () -> input("(0).csv"));
        assertThrows(RuntimeException.class, () -> output("(+1).csv"));
    }

    private void create(String name) throws Exception {
        Files.writeString(directory.resolve(name), "original");
    }

    private String input(String index) {
        var reader = new EgovIndexFileReader<String>();
        reader.setResourceLoader(new DefaultResourceLoader());
        reader.setIndexResource(directory.toUri() + "sales_NDX" + index);
        reader.beforeStep(step());
        return reader.getResource().getFilename();
    }

    private String output(String index) throws Exception {
        return writer(index).getResource().getFilename();
    }

    private EgovIndexFileWriter<String> writer(String index) throws Exception {
        var writer = new EgovIndexFileWriter<String>();
        writer.setIndexResource(directory + "/sales_NDX" + index);
        writer.beforeStep(step());
        return writer;
    }

    private StepExecution step() {
        return new StepExecution("sales", new JobExecution(1L));
    }

}
