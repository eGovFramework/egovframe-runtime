package org.egovframe.rte.itl.integration.support;

import org.egovframe.rte.itl.integration.EgovIntegrationMessage;
import org.egovframe.rte.itl.integration.EgovIntegrationMessageHeader.ResultCode;
import org.egovframe.rte.itl.integration.EgovIntegrationService;
import org.egovframe.rte.itl.integration.EgovIntegrationServiceCallback;
import org.egovframe.rte.itl.integration.message.simple.SimpleMessage;
import org.egovframe.rte.itl.integration.message.simple.SimpleMessageHeader;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * 요청 전송 중 발생한 예외를 응답 메시지의 결과 코드로 알리는지 검증한다.
 */
class ServiceSendFailureTest {

    private final EgovIntegrationMessage request = request();
    private final UnstableService service = new UnstableService();

    @Test
    void synchronousCallerReceivesFailureAndCanRetry() {
        assertSendFailure(service.sendSync(request));
        service.available = true;
        assertSame(request, service.sendSync(request));
    }

    @Test
    void asynchronousCallerReceivesFailure() {
        assertSendFailure(service.sendAsync(request).receive());
    }

    @Test
    void callbackIsNotifiedOfFailure() throws Exception {
        var callbackId = new EgovIntegrationServiceCallback.CallbackId() {
        };
        var received = new CompletableFuture<Map.Entry<EgovIntegrationServiceCallback.CallbackId, EgovIntegrationMessage>>();
        service.sendAsync(request, new EgovIntegrationServiceCallback() {
            @Override
            public CallbackId createId(EgovIntegrationService service, EgovIntegrationMessage requestMessage) {
                return callbackId;
            }

            @Override
            public void onReceive(CallbackId id, EgovIntegrationMessage responseMessage) {
                received.complete(Map.entry(id, responseMessage));
            }
        });
        var notified = received.get(5, TimeUnit.SECONDS);
        assertSame(callbackId, notified.getKey());
        assertSendFailure(notified.getValue());
    }

    private static void assertSendFailure(EgovIntegrationMessage response) {
        assertEquals(ResultCode.FAIL_IN_SENDING_REQUEST, response.getHeader().getResultCode());
        assertEquals("dispatch", response.getHeader().getIntegrationId());
    }

    private static EgovIntegrationMessage request() {
        var header = new SimpleMessageHeader();
        header.setIntegrationId("dispatch");
        return new SimpleMessage(header);
    }

    private static class UnstableService extends AbstractService {
        private volatile boolean available;

        UnstableService() {
            super("dispatch", 5000);
        }

        @Override
        public EgovIntegrationMessage createRequestMessage() {
            return request();
        }

        @Override
        protected EgovIntegrationMessage doSend(EgovIntegrationMessage requestMessage) {
            if (!available) {
                throw new IllegalStateException("connection refused");
            }
            return requestMessage;
        }
    }
}
