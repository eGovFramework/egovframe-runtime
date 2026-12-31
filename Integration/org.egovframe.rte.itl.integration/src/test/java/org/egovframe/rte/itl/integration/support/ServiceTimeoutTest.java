package org.egovframe.rte.itl.integration.support;

import org.egovframe.rte.itl.integration.EgovIntegrationMessage;
import org.egovframe.rte.itl.integration.message.simple.SimpleMessage;
import org.egovframe.rte.itl.integration.message.simple.SimpleMessageHeader;
import org.junit.jupiter.api.Test;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ServiceTimeoutTest {

    @Test
    void negativeTimeoutMustNotSendBeforeValidRetry() throws InterruptedException {
        var sent = new LinkedBlockingQueue<EgovIntegrationMessage>();
        var service = new AbstractService("local", -1L) {
            @Override
            public EgovIntegrationMessage createRequestMessage() {
                return new SimpleMessage(new SimpleMessageHeader());
            }

            @Override
            protected EgovIntegrationMessage doSend(EgovIntegrationMessage request) {
                sent.add(request);
                return request;
            }
        };
        var request = service.createRequestMessage();
        assertThrows(IllegalArgumentException.class, () -> service.sendSync(request));
        assertThrows(IllegalArgumentException.class, () -> service.sendSync(request, -1L));
        assertThrows(IllegalArgumentException.class, () -> service.sendSync(request, Long.MIN_VALUE));
        assertNull(sent.poll(500, TimeUnit.MILLISECONDS), "거부된 요청이 전송됐습니다.");

        assertSame(request, service.sendSync(request, 0L));
        assertSame(request, sent.poll());
        assertNull(sent.poll(), "재시도한 요청이 중복 전송됐습니다.");
    }
}
