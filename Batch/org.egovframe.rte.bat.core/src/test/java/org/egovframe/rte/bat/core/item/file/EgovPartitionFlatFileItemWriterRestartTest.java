package org.egovframe.rte.bat.core.item.file;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.launch.support.TaskExecutorJobLauncher;
import org.springframework.batch.core.partition.support.Partitioner;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.repository.support.JobRepositoryFactoryBean;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.ExecutionContext;
import org.springframework.batch.item.ItemStreamException;
import org.springframework.batch.item.ItemStreamReader;
import org.springframework.batch.item.ItemWriter;
import org.springframework.batch.item.file.transform.PassThroughLineAggregator;
import org.springframework.batch.item.support.CompositeItemWriter;
import org.springframework.batch.item.support.ListItemReader;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.WritableResource;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.core.task.TaskExecutor;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 파티션들이 한 파일을 함께 쓰다가 일부만 실패했을 때, 재시작이 다른 파티션이 커밋한 데이터를 지우지 않는지 검증한다.
 */
class EgovPartitionFlatFileItemWriterRestartTest {

    private static final int ROWS = 4;
    /** Reader 를 여는 시점. 파일을 열기 전이다 */
    private static final int OPEN = -1;
    private static final int CHUNK = 2;

    @TempDir
    Path tempDir;

    private EmbeddedDatabase dataSource;
    private PlatformTransactionManager transactionManager;
    private JobRepository jobRepository;
    private TaskExecutorJobLauncher jobLauncher;
    private TaskExecutor taskExecutor = new SimpleAsyncTaskExecutor();
    private int failAt = CHUNK;

    @BeforeEach
    void setUp() throws Exception {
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
    void restartKeepsRowsCommittedByOtherPartitions() throws Exception {
        Path output = tempDir.resolve("output.txt");

        // p1 은 첫 청크만 커밋하고 실패, p0 은 그 뒤에 모두 커밋하고 완료
        assertEquals(BatchStatus.FAILED, run(writer(output), true, "p1").getStatus());
        assertEquals(List.of("p1-0", "p1-1", "p0-0", "p0-1", "p0-2", "p0-3"), Files.readAllLines(output));

        assertEquals(BatchStatus.COMPLETED, run(writer(output), false).getStatus());
        assertEquals(List.of("p1-0", "p1-1", "p0-0", "p0-1", "p0-2", "p0-3", "p1-2", "p1-3"), Files.readAllLines(output));
    }

    @Test
    void restartsWithTheSameWriterInstance() throws Exception {
        Path output = tempDir.resolve("output.txt");
        EgovPartitionFlatFileItemWriter<String> writer = writerWithHeaderAndFooter(output);

        assertEquals(BatchStatus.FAILED, run(writer, true, "p1").getStatus());
        assertEquals(BatchStatus.COMPLETED, run(writer, false).getStatus());

        assertEquals(List.of("HEADER", "p1-0", "p1-1", "p0-0", "p0-1", "p0-2", "p0-3", "p1-2", "p1-3", "FOOTER"),
                Files.readAllLines(output));
    }

    @Test
    void restartWritesHeaderAndFooterOnlyOnce() throws Exception {
        Path output = tempDir.resolve("output.txt");

        assertEquals(BatchStatus.FAILED, run(writerWithHeaderAndFooter(output), true, "p1").getStatus());
        assertEquals(BatchStatus.COMPLETED, run(writerWithHeaderAndFooter(output), false).getStatus());

        assertEquals(List.of("HEADER", "p1-0", "p1-1", "p0-0", "p0-1", "p0-2", "p0-3", "p1-2", "p1-3", "FOOTER"),
                Files.readAllLines(output));
    }

    @Test
    void restartsFailedPartitionsOneAfterAnother() throws Exception {
        Path output = tempDir.resolve("output.txt");

        assertEquals(BatchStatus.FAILED, run(writerWithHeaderAndFooter(output), true, "p0", "p1").getStatus());
        assertEquals(List.of("HEADER", "p1-0", "p1-1", "p0-0", "p0-1"), Files.readAllLines(output));

        taskExecutor = new SyncTaskExecutor();
        // 둘 중 하나는 완료되고 하나는 다시 실패한다. 실행 순서와 관계없이 푸터가 남으면 안 된다
        assertEquals(BatchStatus.FAILED, run(writerWithHeaderAndFooter(output), false, "p0").getStatus());
        assertFalse(Files.readString(output).contains("FOOTER"));

        assertEquals(BatchStatus.COMPLETED, run(writerWithHeaderAndFooter(output), false).getStatus());
        assertEquals(List.of("HEADER", "p1-0", "p1-1", "p0-0", "p0-1", "p1-2", "p1-3", "p0-2", "p0-3", "FOOTER"),
                Files.readAllLines(output));
    }

    @Test
    void restartWritesFooterOnceWhenPartitionsRunOneAfterAnother() throws Exception {
        Path output = tempDir.resolve("output.txt");

        assertEquals(BatchStatus.FAILED, run(writerWithHeaderAndFooter(output), true, "p0", "p1").getStatus());
        taskExecutor = new SyncTaskExecutor();
        assertEquals(BatchStatus.COMPLETED, run(writerWithHeaderAndFooter(output), false).getStatus());

        List<String> lines = Files.readAllLines(output);
        assertEquals(List.of("HEADER", "p1-0", "p1-1", "p0-0", "p0-1"), lines.subList(0, 5));
        assertEquals(Set.of("p0-2", "p0-3", "p1-2", "p1-3"), Set.copyOf(lines.subList(5, 9)));
        assertEquals(List.of("FOOTER"), lines.subList(9, lines.size()));
    }

    @Test
    void writesFooterWhenAllPartitionsComplete() throws Exception {
        Path output = tempDir.resolve("output.txt");

        assertEquals(BatchStatus.COMPLETED, run(writerWithHeaderAndFooter(output), true).getStatus());

        List<String> lines = Files.readAllLines(output);
        assertEquals(2 + 2 * ROWS, lines.size());
        assertEquals("HEADER", lines.get(0));
        assertEquals("FOOTER", lines.get(lines.size() - 1));
    }

    @Test
    void restartKeepsRowsWhenPartitionFailedBeforeItsFirstCommit() throws Exception {
        Path output = tempDir.resolve("output.txt");

        failAt = 0;
        assertEquals(BatchStatus.FAILED, run(writerWithHeaderAndFooter(output), true, "p1").getStatus());
        assertEquals(BatchStatus.COMPLETED, run(writerWithHeaderAndFooter(output), false).getStatus());

        assertEquals(List.of("HEADER", "p0-0", "p0-1", "p0-2", "p0-3", "p1-0", "p1-1", "p1-2", "p1-3", "FOOTER"),
                Files.readAllLines(output));
    }

    @Test
    void restartKeepsRowsWhenPartitionFailedBeforeOpeningTheFile() throws Exception {
        Path output = tempDir.resolve("output.txt");
        EgovPartitionFlatFileItemWriter<String> writer = writerWithHeaderAndFooter(output);

        failAt = OPEN;
        taskExecutor = new SyncTaskExecutor();
        assertEquals(BatchStatus.FAILED, run(writer, false, "p1").getStatus());
        assertEquals(BatchStatus.COMPLETED, run(writer, false).getStatus());

        assertEquals(List.of("HEADER", "p0-0", "p0-1", "p0-2", "p0-3", "p1-0", "p1-1", "p1-2", "p1-3", "FOOTER"),
                Files.readAllLines(output));
    }

    @Test
    void restartWithoutRemainingRowsKeepsTheSharedFile() throws Exception {
        Path output = tempDir.resolve("output.txt");

        failAt = ROWS;
        assertEquals(BatchStatus.FAILED, run(writer(output), true, "p1").getStatus());
        EgovPartitionFlatFileItemWriter<String> writer = writer(output);
        writer.setShouldDeleteIfEmpty(true);
        assertEquals(BatchStatus.COMPLETED, run(writer, false).getStatus());

        assertEquals(List.of("p1-0", "p1-1", "p0-0", "p0-1", "p0-2", "p0-3", "p1-2", "p1-3"), Files.readAllLines(output));
    }

    @Test
    void keepsAllRowsWhenPartitionsRunOneAfterAnother() throws Exception {
        Path output = tempDir.resolve("output.txt");
        Files.writeString(output, "yesterday\n");

        taskExecutor = new SyncTaskExecutor();
        assertEquals(BatchStatus.COMPLETED, run(writerWithHeaderAndFooter(output), false).getStatus());

        List<String> lines = Files.readAllLines(output);
        assertEquals("HEADER", lines.get(0));
        assertEquals(Set.of("p0-0", "p0-1", "p0-2", "p0-3", "p1-0", "p1-1", "p1-2", "p1-3"), Set.copyOf(lines.subList(1, 9)));
        assertEquals(List.of("FOOTER"), lines.subList(9, lines.size()));
    }

    /**
     * 한 Job 의 두 파티션 Step 이 같은 이름의 worker 를 써도 서로의 파일로 보지 않는다.
     */
    @Test
    void ignoresPartitionsOfAnEarlierStep() throws Exception {
        Path output = tempDir.resolve("output.txt");
        Files.writeString(output, "yesterday\n");
        ItemStreamReader<String> reader = new PartitionReader() {
            @Override
            void beforeRead(String partition, int index) {
            }
        };

        taskExecutor = new SyncTaskExecutor();
        Step first = partitionStep("load:first", "load:worker", reader, writer(tempDir.resolve("first.txt")));
        Step second = partitionStep("load:second", "load:worker", reader, writerWithHeaderAndFooter(output));
        Job job = new JobBuilder("twoStepsJob", jobRepository).start(first).next(second).build();
        assertEquals(BatchStatus.COMPLETED, jobLauncher.run(job, new JobParameters()).getStatus());

        List<String> lines = Files.readAllLines(output);
        assertEquals("HEADER", lines.get(0));
        assertEquals(Set.of("p0-0", "p0-1", "p0-2", "p0-3", "p1-0", "p1-1", "p1-2", "p1-3"), Set.copyOf(lines.subList(1, 9)));
        assertEquals(List.of("FOOTER"), lines.subList(9, lines.size()));
    }

    /**
     * 파티션으로 나누지 않은 Step 은 이름에 ":" 이 있어도 지금처럼 기존 파일을 지우고, 재시작하면 커밋되지 않은 데이터를 자른다.
     */
    @Test
    void stepWithoutPartitionsStillTruncatesUncommittedRows() throws Exception {
        Path output = tempDir.resolve("output.txt");
        Files.writeString(output, "yesterday\n");

        assertEquals(BatchStatus.FAILED, runWithoutPartitions(output, true).getStatus());
        assertEquals(List.of("a", "b", "c", "d"), Files.readAllLines(output));

        assertEquals(BatchStatus.COMPLETED, runWithoutPartitions(output, false).getStatus());
        assertEquals(List.of("a", "b", "c", "d"), Files.readAllLines(output));
    }

    private JobExecution runWithoutPartitions(Path output, boolean failOnSecondChunk) throws Exception {
        EgovPartitionFlatFileItemWriter<String> fileWriter = writer(output);
        fileWriter.setTransactional(false);
        ItemWriter<String> nextWriter = chunk -> {
            if (failOnSecondChunk && chunk.getItems().contains("c")) {
                throw new IllegalStateException("failed after the file was written");
            }
        };
        ListItemReader<String> items = new ListItemReader<>(failOnSecondChunk ? List.of("a", "b", "c", "d") : List.of("c", "d"));
        Step first = new StepBuilder("import:first", jobRepository)
                .tasklet((contribution, chunkContext) -> RepeatStatus.FINISHED, transactionManager)
                .build();
        Step second = new StepBuilder("import:second", jobRepository)
                .<String, String>chunk(CHUNK, transactionManager)
                .reader(items)
                .writer(new CompositeItemWriter<>(List.of(fileWriter, nextWriter)))
                .build();
        return jobLauncher.run(new JobBuilder("plainJob", jobRepository).start(first).next(second).build(), new JobParameters());
    }

    /**
     * 파티션 p0, p1 을 실행한다. failing 에 있는 파티션은 failAt 번째 데이터를 읽을 때 실패한다.
     * 처음 실행할 때는 두 파티션이 모두 열린 뒤 p1 의 첫 청크, p0, p1 의 나머지 순서로 쓰도록 맞춘다.
     */
    private JobExecution run(EgovPartitionFlatFileItemWriter<String> writer, boolean firstRun, String... failing) throws Exception {
        CyclicBarrier opened = new CyclicBarrier(2);
        CountDownLatch firstChunkOfP1 = new CountDownLatch(1);
        CountDownLatch endOfP0 = new CountDownLatch(1);

        ItemStreamReader<String> reader = new PartitionReader() {
            @Override
            void beforeRead(String partition, int index) throws Exception {
                boolean fails = List.of(failing).contains(partition) && index == failAt;
                if (firstRun && index == 0) {
                    opened.await(10, TimeUnit.SECONDS);
                }
                if (firstRun && partition.equals("p0")) {
                    if (index == 0) {
                        await(firstChunkOfP1);
                    }
                    if (fails || index == ROWS) {
                        endOfP0.countDown();
                    }
                }
                if (firstRun && partition.equals("p1") && (fails || index == CHUNK)) {
                    // 다음 청크를 읽기 시작했다 = 첫 청크가 커밋되었다
                    firstChunkOfP1.countDown();
                    await(endOfP0);
                }
                if (fails) {
                    throw new IllegalStateException(partition + " failed");
                }
            }
        };

        Step step = partitionStep("step", "worker", reader, writer);
        return jobLauncher.run(new JobBuilder("partitionRestartJob", jobRepository).start(step).build(), new JobParameters());
    }

    private Step partitionStep(String name, String workerName, ItemStreamReader<String> reader, ItemWriter<String> writer) throws Exception {
        Step worker = new StepBuilder(workerName, jobRepository)
                .<String, String>chunk(CHUNK, transactionManager)
                .reader(reader)
                .writer(writer)
                .build();
        Partitioner partitioner = gridSize -> {
            Map<String, ExecutionContext> contexts = new HashMap<>();
            for (String partition : List.of("p0", "p1")) {
                ExecutionContext context = new ExecutionContext();
                context.putString("partition", partition);
                contexts.put(partition, context);
            }
            return contexts;
        };
        return new StepBuilder(name, jobRepository)
                .partitioner(workerName, partitioner)
                .step(worker)
                .gridSize(2)
                .taskExecutor(taskExecutor)
                .build();
    }

    private EgovPartitionFlatFileItemWriter<String> writer(Path output) throws Exception {
        EgovPartitionFlatFileItemWriter<String> writer = new EgovPartitionFlatFileItemWriter<>();
        WritableResource resource = new FileSystemResource(output);
        writer.setResource(resource);
        writer.setLineAggregator(new PassThroughLineAggregator<>());
        writer.setLineSeparator("\n");
        writer.afterPropertiesSet();
        return writer;
    }

    private EgovPartitionFlatFileItemWriter<String> writerWithHeaderAndFooter(Path output) throws Exception {
        EgovPartitionFlatFileItemWriter<String> writer = writer(output);
        writer.setHeaderCallback(w -> w.write("HEADER"));
        writer.setFooterCallback(w -> w.write("FOOTER"));
        return writer;
    }

    private static void await(CountDownLatch latch) throws InterruptedException {
        assertTrue(latch.await(10, TimeUnit.SECONDS));
    }

    /**
     * 파티션마다 ROWS 건을 읽고, 읽은 위치를 각자의 ExecutionContext 에 저장하는 Reader.
     */
    private abstract static class PartitionReader implements ItemStreamReader<String> {

        private final ThreadLocal<String> partition = new ThreadLocal<>();
        private final ThreadLocal<Integer> index = new ThreadLocal<>();

        abstract void beforeRead(String partition, int index) throws Exception;

        @Override
        public void open(ExecutionContext executionContext) {
            partition.set(executionContext.getString("partition"));
            index.set(executionContext.getInt("index", 0));
            try {
                beforeRead(partition.get(), OPEN);
            } catch (Exception e) {
                throw new ItemStreamException(e);
            }
        }

        @Override
        public void update(ExecutionContext executionContext) {
            executionContext.putInt("index", Math.min(index.get(), ROWS));
        }

        @Override
        public void close() {
            partition.remove();
            index.remove();
        }

        @Override
        public String read() throws Exception {
            int current = index.get();
            beforeRead(partition.get(), current);
            index.set(current + 1);
            return current < ROWS ? partition.get() + "-" + current : null;
        }
    }
}
