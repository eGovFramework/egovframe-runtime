package org.egovframe.rte.itl.integration.message.typed;

import org.egovframe.rte.itl.integration.EgovIntegrationMessageHeader.ResultCode;
import org.egovframe.rte.itl.integration.message.simple.SimpleMessageHeader;
import org.egovframe.rte.itl.integration.type.PrimitiveType;
import org.egovframe.rte.itl.integration.type.RecordType;
import org.egovframe.rte.itl.integration.type.Type;
import org.junit.jupiter.api.Test;

import java.util.GregorianCalendar;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class TypedMessageTest {

    private static final RecordType bodyType = new RecordType("recordA", "RecordA", new HashMap<String, Type>() {
        /**
         *  serialVersion UID
         */
        private static final long serialVersionUID = 1L;

        {
            put("stringValue", PrimitiveType.STRING);
        }
    });

    @Test
    public void testResponseReceiveTimeIsIndependentOfSendTime() {
        var header = new TypedMessage(bodyType).getHeader();
        var sent = new GregorianCalendar(2026, 0, 2, 3, 4, 5);
        var received = new GregorianCalendar(2026, 0, 2, 3, 4, 6);

        header.setResponseSendTime(sent);
        assertNull(header.getResponseReceiveTime());
        header.setResponseReceiveTime(received);

        assertEquals(sent, header.getResponseSendTime());
        assertEquals(received, header.getResponseReceiveTime());
    }

    @Test
    public void testResponseTimesSurviveHeaderConstructionAndCopy() {
        var sent = new GregorianCalendar(2026, 0, 2, 3, 4, 5);
        var received = new GregorianCalendar(2026, 0, 2, 3, 4, 6);
        var header = new TypedMessageHeader("id", "provider", "system", "service", "consumer",
                "client", null, null, sent, received, ResultCode.OK, "ok");

        var copy = new SimpleMessageHeader(header);
        assertEquals(sent, copy.getResponseSendTime());
        assertEquals(received, copy.getResponseReceiveTime());
    }

    @Test
    public void testSetAttachmentsRejectsNullValue() {
        // EgovIntegrationMessage#setAttachments의 javadoc: attachments의 value 값 중 null이 있으면 IllegalArgumentException.
        TypedMessage message = new TypedMessage(bodyType);
        Map<String, Object> attachments = new HashMap<String, Object>();
        attachments.put("key", null);

        assertThrows(IllegalArgumentException.class, () -> message.setAttachments(attachments));
    }

    @Test
    public void testSetAttachmentsRejectsNullValueAmongMultipleEntries() {
        // 뒤쪽 entry 하나만 value 가 null 이어도 검증 실패해야 함
        TypedMessage message = new TypedMessage(bodyType);
        Map<String, Object> attachments = new HashMap<String, Object>();
        attachments.put("first", "ok");
        attachments.put("second", null);

        assertThrows(IllegalArgumentException.class, () -> message.setAttachments(attachments));
    }

    @Test
    public void testPutAttachmentRejectsNullValue() {
        // EgovIntegrationMessage#putAttachment의 javadoc: attachment 값이 null이면 IllegalArgumentException.
        TypedMessage message = new TypedMessage(bodyType);

        assertThrows(IllegalArgumentException.class, () -> message.putAttachment("key", null));
    }

}
