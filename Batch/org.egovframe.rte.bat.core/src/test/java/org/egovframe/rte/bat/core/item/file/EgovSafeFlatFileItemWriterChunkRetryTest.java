package org.egovframe.rte.bat.core.item.file;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.item.Chunk;
import org.springframework.batch.item.ExecutionContext;
import org.springframework.batch.item.file.transform.PassThroughLineAggregator;
import org.springframework.batch.support.transaction.ResourcelessTransactionManager;
import org.springframework.core.io.FileSystemResource;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 청크 재시도(트랜잭션 롤백 후 같은 청크로 write() 재호출) 시 쓴 바이트 수를 누적 카운터로 세면 실제 파일 크기와
 * 무관하게 계속 누적되어, 한도 이내인 파일도 부당하게 거부하는 문제를 검증한다.
 */
public class EgovSafeFlatFileItemWriterChunkRetryTest {

    @TempDir
    Path tempDir;

    private EgovSafeFlatFileItemWriter<String> writer(File destination, long maxBytes) throws Exception {
        EgovSafeFlatFileItemWriter<String> writer = new EgovSafeFlatFileItemWriter<>();
        writer.setResource(new FileSystemResource(destination));
        writer.setLineAggregator(new PassThroughLineAggregator<>());
        writer.setLineSeparator("\n");
        writer.setMaxFileSizeBytes(maxBytes);
        writer.afterPropertiesSet();
        return writer;
    }

    @Test
    public void testRetriedChunkAfterRollbackIsNotRejectedWhenActualFileSizeIsWithinLimit() throws Exception {
        File destination = tempDir.resolve("retry.dat").toFile();
        // "LINE-1" + "\n" = 7 bytes. 청크 하나만큼만 허용, 같은 청크가 두 번 누적되면 한도 초과
        EgovSafeFlatFileItemWriter<String> writer = writer(destination, 7);
        Chunk<String> chunk = new Chunk<>(List.of("LINE-1"));
        TransactionTemplate transactionTemplate = new TransactionTemplate(new ResourcelessTransactionManager());

        writer.open(new ExecutionContext());
        try {
            transactionTemplate.executeWithoutResult(status -> {
                assertDoesNotThrow(() -> writer.write(chunk), "첫 시도는 한도 이내이므로 성공해야 한다");
                status.setRollbackOnly();
            });

            transactionTemplate.executeWithoutResult(status ->
                    assertDoesNotThrow(() -> writer.write(chunk), "롤백된 청크는 파일 크기 한도에 포함되지 않아야 한다"));
        } finally {
            writer.close();
        }

        assertEquals(List.of("LINE-1"),
                Files.readAllLines(tempDir.resolve("retry.dat" + EgovSafeFlatFileItemWriter.TMP_SUFFIX)));
    }

}
