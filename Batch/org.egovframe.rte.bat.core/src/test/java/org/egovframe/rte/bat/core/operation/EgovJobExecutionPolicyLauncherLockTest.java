package org.egovframe.rte.bat.core.operation;

import org.egovframe.rte.bat.core.operation.lock.EgovJdbcResourceLock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobExecutionAlreadyRunningException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 실행 조회와 실행 등록 사이에 다른 서버가 같은 Job 을 띄우지 못하는지 검증한다.
 */
class EgovJobExecutionPolicyLauncherLockTest {

    private final JobParameters parameters = new JobParameters();
    private final List<String> launched = new ArrayList<>();
    private final EgovJobExecutionPolicyLauncherTest.StubJobExplorer explorer = new EgovJobExecutionPolicyLauncherTest.StubJobExplorer();
    private JdbcTemplate jdbc;
    private EgovJdbcResourceLock lock;

    @BeforeEach
    void createLockTable() {
        jdbc = new JdbcTemplate(new DriverManagerDataSource("jdbc:hsqldb:mem:launchlock", "sa", ""));
        jdbc.execute("CREATE TABLE EGOV_BATCH_RESOURCE_LOCK (RESOURCE_ID VARCHAR(200) PRIMARY KEY, "
                + "OWNER_ID VARCHAR(200) NOT NULL, ACQUIRED_TIME TIMESTAMP NOT NULL)");
        lock = new EgovJdbcResourceLock(jdbc.getDataSource());
    }

    @AfterEach
    void shutdown() {
        jdbc.execute("SHUTDOWN");
    }

    @Test
    void anotherServerCannotLaunchTheSameJobBeforeItIsRegistered() throws Exception {
        var serverB = server((job, params) -> {
            launched.add("B:" + job.getName());
            return null;
        });
        // A 가 실행 중인 Job 이 없음을 확인하고 아직 실행을 등록하지 않은 시점
        var serverA = server((job, params) -> {
            assertThrows(JobExecutionAlreadyRunningException.class, () -> serverB.run(job, params));
            serverB.run(job("report"), params);
            launched.add("A:" + job.getName());
            return null;
        });

        serverA.run(job("settlement"), parameters);
        assertEquals(List.of("B:report", "A:settlement"), launched);

        serverB.run(job("settlement"), parameters);
        assertEquals(List.of("B:report", "A:settlement", "B:settlement"), launched);
    }

    @Test
    void rejectedOrFailedLaunchDoesNotKeepTheLock() throws Exception {
        explorer.addRunning("settlement", 1L, LocalDateTime.now());
        var failing = server((job, params) -> {
            throw new IllegalStateException("launch failed");
        });
        assertThrows(JobExecutionAlreadyRunningException.class, () -> failing.run(job("settlement"), parameters));
        explorer.running.clear();
        assertThrows(IllegalStateException.class, () -> failing.run(job("settlement"), parameters));

        server((job, params) -> {
            launched.add("retry");
            return null;
        }).run(job("settlement"), parameters);
        assertEquals(List.of("retry"), launched);
    }

    @Test
    void expiredLockDoesNotAllowDuplicateOfRunningJob() throws Exception {
        lock.setExpireMillis(1);
        var serverB = server((job, params) -> {
            launched.add("B");
            return null;
        });
        server((job, params) -> {
            explorer.addRunning(job.getName(), 1L, LocalDateTime.now());
            pause();
            var rejected = assertThrows(JobExecutionAlreadyRunningException.class, () -> serverB.run(job, params));
            // 만료된 락은 넘겨받았지만 실행 이력 조회에서 거부된 경우
            assertTrue(rejected.getMessage().contains("already running"), rejected.getMessage());
            launched.add("A");
            return null;
        }).run(job("settlement"), parameters);
        assertEquals(List.of("A"), launched);
    }

    @Test
    void lockReleaseFailureKeepsTheExecutionResult() throws Exception {
        var execution = new JobExecution(7L);
        var result = server((job, params) -> {
            jdbc.execute("DROP TABLE EGOV_BATCH_RESOURCE_LOCK");
            return execution;
        }).run(job("settlement"), parameters);
        assertSame(execution, result);
    }

    private EgovJobExecutionPolicyLauncher server(JobLauncher delegate) {
        var launcher = new EgovJobExecutionPolicyLauncher(delegate, explorer);
        launcher.setLaunchLock(lock);
        return launcher;
    }

    private static void pause() {
        try {
            Thread.sleep(20);
        } catch (InterruptedException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static Job job(String name) {
        return new Job() {
            @Override
            public String getName() {
                return name;
            }

            @Override
            public void execute(JobExecution execution) {
            }
        };
    }
}
