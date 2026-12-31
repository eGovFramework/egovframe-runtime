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
package org.egovframe.rte.bat.core.operation;

import org.egovframe.rte.bat.core.operation.lock.EgovJdbcResourceLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersInvalidException;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobExecutionAlreadyRunningException;
import org.springframework.batch.core.repository.JobInstanceAlreadyCompleteException;
import org.springframework.batch.core.repository.JobRestartException;
import org.springframework.dao.DataAccessException;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;

/**
 * 실행 정책을 적용하는 {@link JobLauncher} 데코레이터.
 *
 * <p>Spring Batch 기본 동작은 <b>같은 JobInstance(같은 파라미터)</b>의 중복만 막으므로, 다른 파라미터로 같은 Job 을 동시에
 * 또 띄우는 것은 막지 못한다. 이 데코레이터는 실행 시작 전에 {@link JobExplorer}(배치 메타테이블)를 조회해 다음 정책을
 * 적용한다. 메타테이블을 공유하는 멀티서버 환경에서도 같은 기준으로 동작한다.</p>
 * <ul>
 *   <li><b>같은 Job 이름 중복 실행 차단</b>({@code blockDuplicateJobName}, 기본 true) — 위반 시 Spring Batch 표준
 *       {@link JobExecutionAlreadyRunningException}</li>
 *   <li><b>전체 동시 실행 Job 수 제한</b>({@code maxConcurrentJobs}, 기본 0 = 무제한) — 위반 시
 *       {@link EgovBatchPolicyViolationException}</li>
 *   <li><b>고아 RUNNING 무시</b>({@code staleExecutionTimeoutMillis}, 기본 0 = 사용 안 함) — 서버 다운 등으로 RUNNING 으로
 *       남은 실행이 lastUpdated 기준 임계를 넘으면 집계에서 제외한다</li>
 * </ul>
 *
 * <pre>
 * &lt;bean id="policyJobLauncher" class="org.egovframe.rte.bat.core.operation.EgovJobExecutionPolicyLauncher"&gt;
 *     &lt;constructor-arg ref="jobLauncher"/&gt;
 *     &lt;constructor-arg ref="jobExplorer"/&gt;
 *     &lt;property name="maxConcurrentJobs" value="5"/&gt;
 *     &lt;property name="staleExecutionTimeoutMillis" value="3600000"/&gt;
 * &lt;/bean&gt;
 * </pre>
 *
 * <p>기본 설정은 조회와 실행 사이에 다른 서버가 같은 Job 을 띄우는 경합까지 막지는 않는다. 여러 서버가 같은 Job 을 실행하거나
 * 재시작할 수 있으면 {@code launchLock} 에 {@link EgovJdbcResourceLock} 을 지정한다. Step 에 거는
 * {@code EgovResourceLockStepListener} 는 실행이 등록된 뒤에 동작하므로 동시 재시작의 중복 처리를 막지 못한다.</p>
 *
 * <pre>
 * &lt;bean id="launchLock" class="org.egovframe.rte.bat.core.operation.lock.EgovJdbcResourceLock"&gt;
 *     &lt;constructor-arg ref="dataSource"/&gt;
 *     &lt;property name="expireMillis" value="60000"/&gt;
 * &lt;/bean&gt;
 * &lt;!-- policyJobLauncher 에 추가 --&gt;
 * &lt;property name="launchLock" ref="launchLock"/&gt;
 * </pre>
 *
 * @author 실행환경 개발팀
 * @since 5.1
 * @version 1.0
 * <pre>
 * 개정이력(Modification Information)
 *
 * 수정일		수정자				수정내용
 * ----------------------------------------------
 * 2026.09.10	실행환경 개발팀		최초 생성
 * </pre>
 */
public class EgovJobExecutionPolicyLauncher implements JobLauncher {

    private static final Logger LOGGER = LoggerFactory.getLogger(EgovJobExecutionPolicyLauncher.class);

    private final JobLauncher delegate;
    private final JobExplorer jobExplorer;

    private boolean blockDuplicateJobName = true;
    private int maxConcurrentJobs = 0;
    private long staleExecutionTimeoutMillis = 0L;
    private EgovJdbcResourceLock launchLock;

    /**
     * @param delegate    실제 실행을 맡길 JobLauncher
     * @param jobExplorer 실행 중 JobExecution 을 조회할 JobExplorer
     * @throws IllegalArgumentException 인자가 null 인 경우
     */
    public EgovJobExecutionPolicyLauncher(JobLauncher delegate, JobExplorer jobExplorer) {
        if (delegate == null || jobExplorer == null) {
            throw new IllegalArgumentException("delegate and jobExplorer must not be null");
        }
        this.delegate = delegate;
        this.jobExplorer = jobExplorer;
    }

    /**
     * 같은 Job 이름 중복 실행 차단 여부(기본 true).
     */
    public void setBlockDuplicateJobName(boolean blockDuplicateJobName) {
        this.blockDuplicateJobName = blockDuplicateJobName;
    }

    /**
     * 전체 동시 실행 Job 수 상한(기본 0 = 무제한).
     */
    public void setMaxConcurrentJobs(int maxConcurrentJobs) {
        this.maxConcurrentJobs = maxConcurrentJobs;
    }

    /**
     * lastUpdated 가 이 시간(ms) 이상 갱신되지 않은 RUNNING 실행을 고아로 보아 집계에서 제외한다(기본 0 = 사용 안 함).
     */
    public void setStaleExecutionTimeoutMillis(long staleExecutionTimeoutMillis) {
        this.staleExecutionTimeoutMillis = staleExecutionTimeoutMillis;
    }

    /**
     * 같은 Job 이름의 실행 조회와 실행을 한 서버만 하도록 막는 DB 락(기본 null = 사용 안 함).
     *
     * <p>{@code blockDuplicateJobName} 이 true 일 때 적용하며, 락을 얻지 못하면 기다리지 않고
     * {@link JobExecutionAlreadyRunningException} 을 던진다. 위임한 {@link JobLauncher} 가 반환할 때까지 락을 유지한다. 서버
     * 다운으로 남은 락을 자동으로 정리하려면 락의 {@code expireMillis} 를 지정한다. Job 이 실행 중일 때 락이 만료되어도 실행 이력
     * 조회에서 중복을 거부하므로 Job 의 전체 실행 시간보다 짧게 지정해도 된다.</p>
     */
    public void setLaunchLock(EgovJdbcResourceLock launchLock) {
        this.launchLock = launchLock;
    }

    @Override
    public JobExecution run(Job job, JobParameters jobParameters) throws JobExecutionAlreadyRunningException,
            JobRestartException, JobInstanceAlreadyCompleteException, JobParametersInvalidException {

        if (launchLock == null || !blockDuplicateJobName) {
            return launch(job, jobParameters);
        }
        String resourceId = "job-launch:" + job.getName();
        String ownerId = UUID.randomUUID().toString();
        if (!launchLock.tryAcquire(resourceId, ownerId)) {
            throw new JobExecutionAlreadyRunningException("Job '" + job.getName()
                    + "' is being launched by another server; duplicate launch is blocked by policy");
        }
        try {
            return launch(job, jobParameters);
        } finally {
            releaseLaunchLock(resourceId, ownerId);
        }
    }

    private void releaseLaunchLock(String resourceId, String ownerId) {
        try {
            launchLock.release(resourceId, ownerId);
        } catch (DataAccessException ex) {
            // 이미 끝난 실행의 결과나 예외를 락 해제 실패로 덮어쓰지 않는다
            LOGGER.error("Failed to release launch lock '{}' owned by {}", resourceId, ownerId, ex);
        }
    }

    private JobExecution launch(Job job, JobParameters jobParameters) throws JobExecutionAlreadyRunningException,
            JobRestartException, JobInstanceAlreadyCompleteException, JobParametersInvalidException {

        if (blockDuplicateJobName) {
            long runningSameName = countRunning(job.getName());
            if (runningSameName > 0) {
                throw new JobExecutionAlreadyRunningException(
                        "Job '" + job.getName() + "' is already running (" + runningSameName
                                + " execution(s)); duplicate launch is blocked by policy");
            }
        }

        if (maxConcurrentJobs > 0) {
            long totalRunning = 0;
            for (String jobName : jobExplorer.getJobNames()) {
                totalRunning += countRunning(jobName);
            }
            if (totalRunning >= maxConcurrentJobs) {
                throw new EgovBatchPolicyViolationException(
                        "Max concurrent jobs exceeded: running=" + totalRunning + ", max=" + maxConcurrentJobs
                                + " (launch of '" + job.getName() + "' rejected)");
            }
        }

        LOGGER.debug("Execution policy passed - launching job '{}'", job.getName());
        return delegate.run(job, jobParameters);
    }

    private long countRunning(String jobName) {
        Set<JobExecution> running = jobExplorer.findRunningJobExecutions(jobName);
        if (running == null || running.isEmpty()) {
            return 0;
        }
        if (staleExecutionTimeoutMillis <= 0) {
            return running.size();
        }
        long count = 0;
        for (JobExecution execution : running) {
            if (!isStale(execution)) {
                count++;
            }
        }
        return count;
    }

    private boolean isStale(JobExecution execution) {
        LocalDateTime lastUpdated = execution.getLastUpdated();
        if (lastUpdated == null) {
            lastUpdated = execution.getStartTime();
        }
        if (lastUpdated == null) {
            return false;
        }
        boolean stale = Duration.between(lastUpdated, LocalDateTime.now()).toMillis() > staleExecutionTimeoutMillis;
        if (stale) {
            LOGGER.warn("Ignoring stale RUNNING execution id={} of job '{}' (lastUpdated={})", execution.getId(),
                    execution.getJobInstance() == null ? "?" : execution.getJobInstance().getJobName(), lastUpdated);
        }
        return stale;
    }

}
