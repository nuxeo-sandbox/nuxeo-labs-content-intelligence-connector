/*
 * (C) Copyright 2026 Hyland (http://hyland.com/) and others.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Contributors:
 *     Thibaud Arguillere (With the help of Opencode/Claude Opus for the Web UI port from a Studio project)
 */
package org.nuxeo.labs.hyland.content.intelligence.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.nuxeo.ecm.automation.AutomationService;
import org.nuxeo.ecm.automation.OperationContext;
import org.nuxeo.ecm.automation.test.AutomationFeature;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.CoreSession;
import org.nuxeo.labs.hyland.content.intelligence.automation.discovery.CICKDAskQuestionForUIOp;
import org.nuxeo.labs.hyland.content.intelligence.automation.discovery.HylandKDAskQuestionAndGetAnswerOp;
import org.nuxeo.labs.hyland.content.intelligence.service.CICServiceConstants;
import org.nuxeo.labs.hyland.content.intelligence.service.ServicesUtils;
import org.nuxeo.labs.hyland.content.intelligence.service.discovery.HylandKDService;
import org.nuxeo.labs.hyland.content.intelligence.service.discovery.HylandKDServiceImpl;
import org.nuxeo.labs.hyland.content.intelligence.service.discovery.KDDescriptor;
import org.nuxeo.runtime.test.runner.Deploy;
import org.nuxeo.runtime.test.runner.Features;
import org.nuxeo.runtime.test.runner.FeaturesRunner;

/**
 * Knowledge Discovery plumbing that can be checked without calling Content Intelligence: payload and headers
 * building, parsing of the references, and the deprecated single-shot operation. Runs fully offline.
 *
 * @since 2025.25
 */
@RunWith(FeaturesRunner.class)
@Features(AutomationFeature.class)
@Deploy("nuxeo-hyland-content-intelligence-connector-core")
public class TestKDConversationOffline {

    protected static final String UUID_1 = "11111111-2222-4333-8444-555555555555";

    protected static final String UUID_2 = "66666666-7777-4888-9999-aaaaaaaaaaaa";

    @Inject
    protected CoreSession session;

    @Inject
    protected AutomationService automationService;

    @Inject
    protected HylandKDService kdService;

    // ====================> Payload of start/continue conversation

    @Test
    public void conversationPayloadShouldOmitAnEmptyContext() {

        // KD rejects "contextObjectIds": null with a 400, so the field must be absent when there is no context.
        for (List<String> noContext : Arrays.asList(null, List.<String> of(), Arrays.asList(" ", null))) {
            JSONObject payload = HylandKDServiceImpl.buildConversationPayload("Q?", noContext, null);
            assertFalse("Unexpected contextObjectIds for " + noContext, payload.has("contextObjectIds"));
            assertEquals("Q?", payload.getString("question"));
        }
    }

    @Test
    public void conversationPayloadShouldHoldTheContextAndTheDynamicFilter() {

        JSONObject payload = HylandKDServiceImpl.buildConversationPayload("Q?", Arrays.asList(UUID_1, "", UUID_2),
                null);
        JSONArray ids = payload.getJSONArray("contextObjectIds");
        assertEquals(2, ids.length());
        assertEquals(UUID_1, ids.getString(0));
        assertEquals(UUID_2, ids.getString(1));
        // Blank dynamic filter: explicit JSON null, accepted by KD
        assertTrue(payload.has("dynamicFilter"));
        assertTrue(payload.isNull("dynamicFilter"));

        payload = HylandKDServiceImpl.buildConversationPayload("Q?", null, "{\"logicalOperator\":\"And\"}");
        assertEquals("And", payload.getJSONObject("dynamicFilter").getString("logicalOperator"));
    }

    @Test
    public void jsonArrayStrToListShouldSkipBlankEntries() {

        assertNull(ServicesUtils.jsonArrayStrToList(null));
        assertNull(ServicesUtils.jsonArrayStrToList("  "));
        assertEquals(List.of(), ServicesUtils.jsonArrayStrToList("[]"));
        assertEquals(List.of(UUID_1, "3"),
                ServicesUtils.jsonArrayStrToList("[\"" + UUID_1 + "\", \"\", null, 3]"));
    }

    // ====================> References of a conversation message

    @Test
    public void shouldExtractValidatedReferencedDocIds() {

        JSONArray refs = new JSONArray();
        refs.put(new JSONObject().put("documentId", "source__" + UUID_1));
        // Last segment, even when the source itself contains "__"
        refs.put(new JSONObject().put("documentId", "some__source__" + UUID_2));
        // Duplicate
        refs.put(new JSONObject().put("documentId", "other__" + UUID_1));
        // Not UUIDs: skipped. UUID.fromString alone would accept the lenient "1-2-3-4-5".
        refs.put(new JSONObject().put("documentId", "source__not-a-uuid"));
        refs.put(new JSONObject().put("documentId", "source__1-2-3-4-5"));
        refs.put(new JSONObject().put("documentId", "source__" + UUID_1 + "' OR 1=1"));
        // No documentId, or not an object
        refs.put(new JSONObject());
        refs.put(JSONObject.NULL);
        JSONObject message = new JSONObject().put("documentReferences", refs);

        assertEquals(List.of(UUID_1, UUID_2), CICKDAskQuestionForUIOp.extractReferencedDocIds(message));
    }

    @Test
    public void extractReferencedDocIdsShouldTolerateMissingData() {

        assertEquals(List.of(), CICKDAskQuestionForUIOp.extractReferencedDocIds(null));
        assertEquals(List.of(), CICKDAskQuestionForUIOp.extractReferencedDocIds(new JSONObject()));
        assertEquals(List.of(), CICKDAskQuestionForUIOp.extractReferencedDocIds(
                new JSONObject().put("documentReferences", JSONObject.NULL)));
    }

    // ====================> Headers (Hxp-App)

    @Test
    public void defaultContributionShouldUseTheLegacyHxpApp() {

        KDDescriptor desc = kdService.getKDDescriptor(CICServiceConstants.CONFIG_DEFAULT);
        assertEquals(HylandKDServiceImpl.HXP_APP_DEFAULT, desc.getHxpApp());
    }

    @Test
    public void headersShouldUseTheConfiguredHxpAppOrTheDefault() {

        // Blank: a copy of the default contribution made before <hxpApp> existed
        for (String blank : Arrays.asList(null, "", "  ")) {
            Map<String, String> headers = HylandKDServiceImpl.buildHeaders("tok", "env", blank, null);
            assertEquals(HylandKDServiceImpl.HXP_APP_DEFAULT, headers.get("Hxp-App"));
        }

        Map<String, String> headers = HylandKDServiceImpl.buildHeaders("tok", "env", "cin-ece-kd", null);
        assertEquals("cin-ece-kd", headers.get("Hxp-App"));
        assertEquals("env", headers.get("Hxp-Environment"));
        assertEquals("Bearer tok", headers.get("Authorization"));
    }

    @Test
    public void extraHeadersShouldOverrideWhateverTheCase() {

        Map<String, String> extra = new HashMap<>();
        extra.put("hxp-app", "from-extra-headers");
        extra.put("X-Custom", "custom");

        Map<String, String> headers = HylandKDServiceImpl.buildHeaders("tok", "env", "cin-ece-kd", extra);

        // A single Hxp-App entry, so HttpURLConnection cannot receive two values in hash order
        assertEquals(1, headers.keySet().stream().filter("Hxp-App"::equalsIgnoreCase).count());
        assertEquals("from-extra-headers", headers.get("Hxp-App"));
        assertEquals("custom", headers.get("X-Custom"));
    }

    // ====================> Deprecated single-shot operation

    @Test
    @SuppressWarnings("deprecation")
    public void askQuestionAndGetAnswerShouldOnlyReturnTheDeprecation() throws Exception {

        // With the parameters an existing chain passes, and with none at all (question is no longer required).
        Map<String, Object> legacyParams = new HashMap<>();
        legacyParams.put("question", "How many documents?");
        legacyParams.put("contextObjectIdsJsonArrayStr", "[\"" + UUID_1 + "\"]");

        for (Map<String, Object> params : List.of(legacyParams, new HashMap<String, Object>())) {
            OperationContext ctx = new OperationContext(session);
            Blob result = (Blob) automationService.run(ctx, HylandKDAskQuestionAndGetAnswerOp.ID, params);
            JSONObject resultJson = new JSONObject(result.getString());

            assertEquals(HylandKDAskQuestionAndGetAnswerOp.RESPONSE_CODE_GONE, resultJson.getInt("responseCode"));
            String message = resultJson.getString("responseMessage");
            assertTrue(message, message.contains("HylandKnowledgeDiscovery.startConversation"));
            assertTrue(resultJson.getJSONObject("response").isEmpty());
        }
    }

}
