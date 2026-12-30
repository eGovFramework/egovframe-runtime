package org.egovframe.rte.bat.core.item.file;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.launch.support.TaskExecutorJobLauncher;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.repository.support.JobRepositoryFactoryBean;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.ItemReader;
import org.springframework.batch.item.ItemStreamException;
import org.springframework.batch.item.file.builder.FlatFileItemReaderBuilder;
import org.springframework.batch.item.file.mapping.PassThroughLineMapper;
import org.springframework.batch.item.file.transform.PassThroughLineAggregator;
import org.springframework.batch.item.support.ListItemReader;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 산출 파일을 완성하지 못하면(최종 파일명으로 교체 실패, 푸터 쓰기 실패) Step 이 COMPLETED 가 아니라 FAILED 로 끝나는지,
 * 실패한 뒤 재시작하면 처음부터 다시 읽어 빠진 항목이 없는지 실제 Job 으로 검증한다.
 */
class EgovSafeFlatFileItemWriterFailureTest {

    @TempDir
    Path tempDir;

    private Path destination;
    private Path temporary;
    private final AtomicBoolean nextStepExecuted = new AtomicBoolean();

    private EmbeddedDatabase dataSource;
    private PlatformTransactionManager transactionManager;
    private JobRepository jobRepository;
    private TaskExecutorJobLauncher jobLauncher;

    @BeforeEach
    void setUp() throws Exception {
        destination = tempDir.resolve("daily.dat");
        temporary = tempDir.resolve("daily.dat" + EgovSafeFlatFileItemWriter.TMP_SUFFIX);

        dataSource = new EmbeddedDatabaseBuilder()
                .setType(EmbeddedDatabaseType.HSQL)
                .generateUniqueName(true)
                .addScript("classpath:org/springframework/batch/core/schema-hsqldb.sql")
                .build();
        transactionManager = new JdbcTransactionManager(dataSource);

        JobRepositoryFactoryBean factory = new JobRepositoryFactoryBean();
        factory.setDataSource(dataSource);
        factory.setTransactionManager(transactionManager);
        factory.afterPropertiesSet();
        jobRepository = factory.getObject();

        jobLauncher = new TaskExecutorJobLauncher();
        jobLauncher.setJobRepository(jobRepository);
        jobLauncher.afterPropertiesSet();
    }

    @AfterEach
    void tearDown() {
        dataSource.shutdown();
    }

    @Test
    void failsTheStepWhenTheOutputCannotBeMovedToTheFinalName() throws Exception {
        blockDestination();

        JobExecution jobExecution = run(writer(), rows());

        assertFailed(jobExecution, "Failed to commit output file");
        assertFalse(Files.exists(temporary));
        assertFalse(nextStepExecuted.get());
    }

    @Test
    void canBeRestartedAfterTheCauseIsRemoved() throws Exception {
        blockDestination();
        assertEquals(BatchStatus.FAILED, run(writer(), rows()).getStatus());

        unblockDestination();

        assertEquals(BatchStatus.COMPLETED, run(writer(), rows()).getStatus());
        assertEquals(List.of("NEW-1", "NEW-2", "NEW-3"), Files.readAllLines(destination));
        assertTrue(nextStepExecuted.get());
    }

    @Test
    void failsTheStepAndKeepsTheExistingOutputWhenTheFooterCannotBeWritten() throws Exception {
        Files.write(destination, List.of("OLD"));

        JobExecution jobExecution = run(writerWithBrokenFooter(), rows());

        assertFailed(jobExecution, "Failed to write footer before closing");
        assertEquals(List.of("OLD"), Files.readAllLines(destination));
        assertFalse(Files.exists(temporary));
        assertFalse(nextStepExecuted.get());
    }

    @Test
    void failsTheStepWhenTheFooterCallbackThrowsRuntimeException() throws Exception {
        EgovSafeFlatFileItemWriter<String> writer = writer();
        writer.setFooterCallback(output -> {
            throw new IllegalStateException("footer bug");
        });

        JobExecution jobExecution = run(writer, rows());

        assertEquals(BatchStatus.FAILED, jobExecution.getStatus());
        assertEquals("footer bug", onlyStep(jobExecution).getFailureExceptions().get(0).getMessage());
        assertFalse(Files.exists(destination));
        assertFalse(Files.exists(temporary));
    }

    @Test
    void keepsTheOriginalFailureWhenClosingAlsoFails() throws Exception {
        ItemReader<String> brokenReader = () -> {
            throw new IllegalStateException("read error");
        };

        JobExecution jobExecution = run(writerWithBrokenFooter(), brokenReader);

        StepExecution stepExecution = onlyStep(jobExecution);
        assertEquals(BatchStatus.FAILED, stepExecution.getStatus());
        assertEquals("read error", stepExecution.getFailureExceptions().get(0).getMessage());
        assertTrue(stepExecution.getExitStatus().getExitDescription().contains("read error"));
        assertFalse(Files.exists(destination));
        assertFalse(Files.exists(temporary));
    }

    @Test
    void completesWithoutOutputWhenTheEmptyOutputIsDeleted() throws Exception {
        EgovSafeFlatFileItemWriter<String> writer = writer();
        writer.setShouldDeleteIfEmpty(true);

        JobExecution jobExecution = run(writer, new ListItemReader<>(List.of()));

        assertEquals(BatchStatus.COMPLETED, jobExecution.getStatus());
        assertFalse(Files.exists(destination));
        assertTrue(nextStepExecuted.get());
    }

    @Test
    void keepsTheStoppedStatusWhenClosingFails() throws Exception {
        StepExecution stepExecution = new StepExecution("export", new JobExecution(1L));
        EgovSafeFlatFileItemWriter<String> writer = writerWithBrokenFooter();

        writer.beforeStep(stepExecution);
        writer.open(stepExecution.getExecutionContext());
        stepExecution.setStatus(BatchStatus.STOPPED);
        stepExecution.setExitStatus(ExitStatus.STOPPED);

        assertEquals(ExitStatus.STOPPED.getExitCode(), writer.afterStep(stepExecution).getExitCode());
        assertEquals(BatchStatus.STOPPED, stepExecution.getStatus());
        assertFalse(Files.exists(temporary));
    }

    @Test
    void readsFromTheBeginningWhenRestartedAfterTheOutputCannotBeMoved() throws Exception {
        blockDestination();
        assertEquals(BatchStatus.FAILED, run(writer(), rowsWithSavedPosition()).getStatus());

        unblockDestination();

        assertEquals(BatchStatus.COMPLETED, run(writer(), rowsWithSavedPosition()).getStatus());
        assertEquals(List.of("NEW-1", "NEW-2", "NEW-3"), Files.readAllLines(destination));
    }

    @Test
    void readsFromTheBeginningWhenRestartedAfterAnItemFails() throws Exception {
        EgovSafeFlatFileItemWriter<String> writer = writer();
        writer.setLineAggregator(item -> {
            if ("NEW-3".equals(item)) {
                throw new IllegalStateException("bad item");
            }
            return item;
        });
        // 청크 크기가 2 이므로 NEW-1, NEW-2 를 커밋한 뒤 실패한다
        JobExecution failed = run(writer, rowsWithSavedPosition());
        assertEquals(BatchStatus.FAILED, failed.getStatus());
        assertEquals(1, onlyStep(failed).getCommitCount());

        assertEquals(BatchStatus.COMPLETED, run(writer(), rowsWithSavedPosition()).getStatus());
        assertEquals(List.of("NEW-1", "NEW-2", "NEW-3"), Files.readAllLines(destination));
    }

    @Test
    void keepsTheContextValuesThatExistedBeforeTheStepStarted() throws Exception {
        StepExecution stepExecution = new StepExecution("partition0", new JobExecution(1L));
        stepExecution.getExecutionContext().putString("fileName", "part-0.dat");
        EgovSafeFlatFileItemWriter<String> writer = writer();

        writer.beforeStep(stepExecution);
        writer.open(stepExecution.getExecutionContext());
        stepExecution.getExecutionContext().putInt("reader.read.count", 2);
        stepExecution.setStatus(BatchStatus.FAILED);
        writer.afterStep(stepExecution);

        assertEquals("part-0.dat", stepExecution.getExecutionContext().getString("fileName"));
        assertFalse(stepExecution.getExecutionContext().containsKey("reader.read.count"));
    }

    /** 다른 리스너의 beforeStep 이 먼저 실패하면 이 writer 의 beforeStep 없이 afterStep 만 호출된다 */
    @Test
    void doesNotRestoreTheContextOfThePreviousStep() throws Exception {
        EgovSafeFlatFileItemWriter<String> writer = writer();
        StepExecution previous = new StepExecution("previous", new JobExecution(1L));
        writer.beforeStep(previous);
        writer.open(previous.getExecutionContext());
        previous.setStatus(BatchStatus.COMPLETED);
        writer.afterStep(previous);

        StepExecution next = new StepExecution("next", new JobExecution(1L));
        next.getExecutionContext().putString("owner", "next");
        next.setStatus(BatchStatus.FAILED);
        writer.afterStep(next);

        assertEquals("next", next.getExecutionContext().getString("owner"));
    }

    private void assertFailed(JobExecution jobExecution, String message) {
        StepExecution stepExecution = onlyStep(jobExecution);
        assertEquals(BatchStatus.FAILED, jobExecution.getStatus());
        assertEquals(BatchStatus.FAILED, stepExecution.getStatus());
        assertEquals(ExitStatus.FAILED.getExitCode(), stepExecution.getExitStatus().getExitCode());
        assertTrue(stepExecution.getExitStatus().getExitDescription().contains(message));
        assertEquals(1, stepExecution.getFailureExceptions().size());
        assertInstanceOf(ItemStreamException.class, stepExecution.getFailureExceptions().get(0));
    }

    private StepExecution onlyStep(JobExecution jobExecution) {
        assertEquals(1, jobExecution.getStepExecutions().size());
        return jobExecution.getStepExecutions().iterator().next();
    }

    /** 최종 파일명에 비어 있지 않은 디렉터리를 두어 OS 와 실행 계정에 관계없이 교체를 실패시킨다 */
    private void blockDestination() throws IOException {
        Files.createDirectory(destination);
        Files.createFile(destination.resolve("child"));
    }

    private void unblockDestination() throws IOException {
        Files.delete(destination.resolve("child"));
        Files.delete(destination);
    }

    /** 읽은 위치를 ExecutionContext 에 저장하는 Reader (saveState 기본값 true) */
    private ItemReader<String> rowsWithSavedPosition() {
        return new FlatFileItemReaderBuilder<String>()
                .name("rowsReader")
                .resource(new ByteArrayResource("NEW-1\nNEW-2\nNEW-3\n".getBytes(StandardCharsets.UTF_8)))
                .lineMapper(new PassThroughLineMapper())
                .build();
    }

    private ItemReader<String> rows() {
        return new ListItemReader<>(List.of("NEW-1", "NEW-2", "NEW-3"));
    }

    private EgovSafeFlatFileItemWriter<String> writer() throws Exception {
        EgovSafeFlatFileItemWriter<String> writer = new EgovSafeFlatFileItemWriter<>();
        writer.setResource(new FileSystemResource(destination));
        writer.setLineAggregator(new PassThroughLineAggregator<>());
        writer.afterPropertiesSet();
        return writer;
    }

    private EgovSafeFlatFileItemWriter<String> writerWithBrokenFooter() throws Exception {
        EgovSafeFlatFileItemWriter<String> writer = writer();
        writer.setFooterCallback(output -> {
            throw new IOException("footer error");
        });
        return writer;
    }

    private JobExecution run(EgovSafeFlatFileItemWriter<String> writer, ItemReader<String> reader) throws Exception {
        Step exportStep = new StepBuilder("exportStep", jobRepository)
                .<String, String>chunk(2, transactionManager)
                .reader(reader)
                .writer(writer)
                .build();
        Step nextStep = new StepBuilder("nextStep", jobRepository)
                .tasklet((contribution, chunkContext) -> {
                    nextStepExecuted.set(true);
                    return RepeatStatus.FINISHED;
                }, transactionManager)
                .build();
        return jobLauncher.run(new JobBuilder("exportJob", jobRepository).start(exportStep).next(nextStep).build(),
                new JobParameters());
    }

}
