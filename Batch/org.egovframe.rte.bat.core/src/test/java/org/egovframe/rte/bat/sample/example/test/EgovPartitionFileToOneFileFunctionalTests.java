package org.egovframe.rte.bat.sample.example.test;

import org.egovframe.rte.bat.config.SimpleJobLauncherConfig;
import org.egovframe.rte.bat.config.jobs.PartitionFileToOneFileJob;
import org.egovframe.rte.bat.sample.domain.trade.CustomerCredit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.item.ItemStreamReader;
import org.springframework.batch.test.JobLauncherTestUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * 다수의 파일을 파티셔닝을 이용해 하나의 파일로 처리하는 테스트
 *
 * @author 배치실행개발팀
 * @version 1.0
 * @see <pre>
 * == 개정이력(Modification Information) ==
 *
 *   수정일               수정자               수정내용
 *  -------      --------     ---------------------------
 *  2012. 07.30  배치실행개발팀    최초 생성
 *
 * </pre>
 * @since 2012. 07.30
 */

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = {PartitionFileToOneFileJob.class, SimpleJobLauncherConfig.class})
public class EgovPartitionFileToOneFileFunctionalTests {

    @Autowired
    @Qualifier("inputReader")
    private ItemStreamReader<CustomerCredit> inputReader;

    @Autowired
    @Qualifier("outputTestReader")
    private ObjectProvider<ItemStreamReader<CustomerCredit>> outputTestReader;

    @Autowired
    private JobLauncherTestUtils jobLauncherTestUtils;

    /**
     * 배치작업 테스트
     */
    @Test
    public void testUpdateCredit(@TempDir Path outputDir) throws Exception {
        Map<PartitionCredit, Integer> inputs = PartitionCredit.countRows(inputReader);
        assertFalse(inputs.isEmpty());

        JobExecution jobExecution = jobLauncherTestUtils.launchJob(jobLauncherTestUtils.getUniqueJobParametersBuilder()
                .addString("outputDir", outputDir.toString()).toJobParameters());
        assertEquals(BatchStatus.COMPLETED, jobExecution.getStatus());

        assertEquals(inputs, PartitionCredit.countRows(outputTestReader.getObject(outputDir)));
    }
}
