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
package org.egovframe.rte.itl.integration.type.support;

import org.egovframe.rte.itl.integration.metadata.RecordTypeDefinition;
import org.egovframe.rte.itl.integration.metadata.RecordTypeFieldDefinition;
import org.egovframe.rte.itl.integration.type.ListType;
import org.egovframe.rte.itl.integration.type.NoSuchTypeException;
import org.egovframe.rte.itl.integration.type.RecordType;
import org.egovframe.rte.itl.integration.type.Type;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TypeLoaderUsingMetadataPartialLoadTest {

    private final Map<String, RecordTypeDefinition> definitions = new HashMap<>();

    TypeLoaderUsingMetadataPartialLoadTest() {
        // order 를 읽는 동안 서로 참조하는 orderLine 이 먼저 완성되고 customer 를 마지막에 읽습니다.
        define("order", "lines", "orderLine[]", "buyer", "customer");
        define("orderLine", "order", "order", "quantity", "integer");
        define("customer", "name", "string");
    }

    @Test
    void retryAfterDaoFailureLoadsCompleteTypes() {
        var failOnce = new AtomicBoolean(true);
        var loader = new TypeLoaderUsingMetadata(id -> {
            if ("customer".equals(id) && failOnce.getAndSet(false)) {
                throw new IllegalStateException("temporary failure");
            }
            return definitions.get(id);
        });

        assertThrows(IllegalStateException.class, () -> loader.getType("order"));
        assertComplete(loader.getType("orderLine"));
        assertSame(loader.getType("order"), field(loader.getType("orderLine"), "order"));
    }

    @Test
    void typesCanBeLoadedAfterMissingDefinitionIsRegistered() {
        var customer = definitions.remove("customer");
        var loader = new TypeLoaderUsingMetadata(definitions::get);
        assertThrows(NoSuchTypeException.class, () -> loader.getType("order"));
        assertThrows(NoSuchTypeException.class, () -> loader.getType("orderLine"));

        definitions.put("customer", customer);
        assertComplete(loader.getType("orderLine"));
    }

    @Test
    void anotherThreadNeverSeesIncompleteTypes() throws Exception {
        var firstCall = new AtomicBoolean(true);
        var reached = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var loader = new TypeLoaderUsingMetadata(id -> {
            if ("customer".equals(id) && firstCall.getAndSet(false)) {
                reached.countDown();
                await(release);
            }
            return definitions.get(id);
        });

        var pool = Executors.newSingleThreadExecutor();
        try {
            var loading = pool.submit(() -> loader.getType("order"));
            await(reached);
            assertComplete(loader.getType("orderLine"));
            release.countDown();
            assertSame(loader.getType("order"), loading.get(5, TimeUnit.SECONDS));
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    private static void assertComplete(Type orderLine) {
        var order = field(orderLine, "order");
        assertEquals(Set.of("lines", "buyer"), ((RecordType) order).getFieldTypes().keySet());
        assertEquals("orderLine", ((ListType) field(order, "lines")).getElementType().getId());
        assertEquals("string", field(field(order, "buyer"), "name").getId());
    }

    private static Type field(Type type, String name) {
        return ((RecordType) type).getFieldType(name);
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private void define(String id, String... fields) {
        var types = new LinkedHashMap<String, RecordTypeFieldDefinition>();
        for (int i = 0; i < fields.length; i += 2) {
            types.put(fields[i], new RecordTypeFieldDefinition(fields[i + 1]));
        }
        definitions.put(id, new RecordTypeDefinition(id, id, null, types));
    }

}
