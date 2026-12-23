package com.meepio.middleware.aegis.id.client;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** REMOTE 响应解析与身份校验测试。 */
public class RemoteNextIdResponseParserTest {
    @Test
    public void shouldParseContractResponse() {
        String body = "{\"sceneId\":\"order\",\"slotId\":3,"
                + "\"id\":\"108086391056891904\",\"generatedAtMillis\":1760000000000}";

        NextIdResult result = RemoteNextIdResponseParser.parse(body, "order", 3);

        assertEquals(108086391056891904L, result.getId());
        assertEquals("108086391056891904", result.getIdText());
        assertEquals(1760000000000L, result.getGeneratedAtMillis());
    }

    @Test
    public void shouldRejectNumericIdToProtectCrossLanguagePrecision() {
        try {
            RemoteNextIdResponseParser.parse(
                    "{\"sceneId\":\"order\",\"slotId\":3,\"id\":1000,"
                            + "\"generatedAtMillis\":1760000000000}",
                    "order", 3);
            fail("numeric id must be rejected");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("invalid next-id response"));
        }
    }

    @Test
    public void shouldRejectSceneMismatch() {
        try {
            RemoteNextIdResponseParser.parse(
                    "{\"sceneId\":\"payment\",\"slotId\":3,\"id\":\"1000\","
                            + "\"generatedAtMillis\":1760000000000}",
                    "order", 3);
            fail("scene mismatch must be rejected");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("sceneId mismatch"));
        }
    }

}
