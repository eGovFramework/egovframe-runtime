package org.egovframe.rte.bat.sample.example.test;

import org.egovframe.rte.bat.sample.domain.trade.CustomerCredit;
import org.springframework.batch.item.ExecutionContext;
import org.springframework.batch.item.ItemStreamReader;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

// 파티션 처리 순서는 달라져도 CSV의 고객명·금액별 행 수는 같아야 한다.
record PartitionCredit(String name, BigDecimal credit) {

    static Map<PartitionCredit, Integer> countRows(ItemStreamReader<CustomerCredit> reader) throws Exception {
        Map<PartitionCredit, Integer> rows = new HashMap<>();
        reader.open(new ExecutionContext());
        try {
            CustomerCredit row;
            while ((row = reader.read()) != null) {
                PartitionCredit key = new PartitionCredit(row.getName(), row.getCredit().stripTrailingZeros());
                rows.merge(key, 1, Integer::sum);
            }
            return rows;
        } finally {
            reader.close();
        }
    }
}
