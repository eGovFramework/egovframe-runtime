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
package org.egovframe.rte.bat.core.item.file.mapping;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EgovObjectMapperConcurrencyTest {

    @Test
    void sharedMapperKeepsRowsSeparate() throws Exception {
        var mapper = new EgovObjectMapper<Row>();
        mapper.setType(Row.class);
        mapper.setNames(new String[]{"id", "name"});
        mapper.afterPropertiesSet();

        var pool = Executors.newFixedThreadPool(2);
        try {
            Future<Row> first = pool.submit(() -> mapper.mapObject(List.of("1", "Seoul")));
            Future<Row> second = pool.submit(() -> mapper.mapObject(List.of("2", "Busan")));

            assertEquals("1:Seoul", first.get(10, TimeUnit.SECONDS).toString());
            assertEquals("2:Busan", second.get(10, TimeUnit.SECONDS).toString());
        } finally {
            pool.shutdownNow();
        }
    }

    public static class Row {

        // 두 행의 객체가 모두 생성된 뒤에 나머지 필드를 설정하도록 맞춥니다.
        private static final CyclicBarrier BOTH_CREATED = new CyclicBarrier(2);

        private String id;
        private String name;

        public void setId(String id) throws Exception {
            this.id = id;
            BOTH_CREATED.await(5, TimeUnit.SECONDS);
        }

        public void setName(String name) {
            this.name = name;
        }

        @Override
        public String toString() {
            return id + ":" + name;
        }

    }

}
