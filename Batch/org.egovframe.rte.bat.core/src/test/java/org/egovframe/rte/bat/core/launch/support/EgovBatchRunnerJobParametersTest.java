package org.egovframe.rte.bat.core.launch.support;

import org.egovframe.rte.bat.config.BatchTestConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.launch.JobInstanceAlreadyExistsException;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.transaction.PlatformTransactionManager;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 변환한 파라미터로 실행해도 식별용이 아닌 값이 JobInstance 를 구분하지 않는지 검증한다.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = EgovBatchRunnerJobParametersTest.Config.class)
class EgovBatchRunnerJobParametersTest {

    @Autowired
    private EgovBatchRunner runner;

    @Test
    void nonIdentifyingParameterDoesNotCreateAnotherInstance() throws Exception {
        var completed = runner.getJobExecution(start("20261231", "kim"));
        assertEquals(BatchStatus.COMPLETED, completed.getStatus());
        var operator = completed.getJobParameters().getParameter("operator");
        assertEquals("kim", operator.getValue());
        assertFalse(operator.isIdentifying());

        assertThrows(JobInstanceAlreadyExistsException.class, () -> start("20261231", "lee"));

        var nextDay = runner.getJobExecution(start("20270101", "lee"));
        assertEquals(BatchStatus.COMPLETED, nextDay.getStatus());
    }

    private Long start(String day, String operator) throws Exception {
        JobParameters parameters = new JobParametersBuilder().addString("day", day)
                .addString("operator", operator, false).toJobParameters();
        return runner.start("settlement", runner.convertJobParametersToString(parameters));
    }

    @Configuration
    @Import(BatchTestConfig.class)
    static class Config {
        @Bean
        Job settlement(JobRepository repository, PlatformTransactionManager transactionManager) {
            return new JobBuilder("settlement", repository).start(new StepBuilder("settle", repository)
                    .tasklet((contribution, context) -> RepeatStatus.FINISHED, transactionManager).build()).build();
        }
    }
}
