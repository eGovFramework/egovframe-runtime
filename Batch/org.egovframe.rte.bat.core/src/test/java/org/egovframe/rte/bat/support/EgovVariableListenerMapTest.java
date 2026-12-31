package org.egovframe.rte.bat.support;

import org.junit.jupiter.api.Test;

import java.util.Enumeration;
import java.util.Map;
import java.util.Properties;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 공유 변수 리스너가 돌려준 값이 다른 스레드의 조회에 영향을 받지 않는지 검증한다.
 */
class EgovVariableListenerMapTest {

    private Runnable duringLookup = () -> {
    };

    private final Properties variables = new Properties() {
        @Override
        public Enumeration<?> propertyNames() {
            duringLookup.run();
            return super.propertyNames();
        }
    };

    @Test
    void jobVariablesStayCompleteDuringAnotherLookup() {
        var listener = new EgovJobVariableListener();
        listener.setPros(variables);
        assertStaysComplete(listener::getVariableMap);
    }

    @Test
    void stepVariablesStayCompleteDuringAnotherLookup() {
        var listener = new EgovStepVariableListener();
        listener.setPros(variables);
        assertStaysComplete(listener::getVariableMap);
    }

    private void assertStaysComplete(Supplier<Map<String, Object>> lookup) {
        variables.setProperty("batchId", "B-2026");
        var expected = Map.<String, Object>of("batchId", "B-2026");
        var first = lookup.get();
        // 다른 스레드가 변수를 다시 읽는 도중에 먼저 받은 값을 사용하는 시점
        duringLookup = () -> assertEquals(expected, first);
        assertEquals(expected, lookup.get());
    }
}
