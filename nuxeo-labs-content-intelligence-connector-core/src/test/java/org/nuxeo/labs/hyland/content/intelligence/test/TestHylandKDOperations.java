/*
 * (C) Copyright 2025 Hyland (http://hyland.com/) and others.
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
 *     Michael Vachette
 *     Thibaud Arguillere (With the help of Opencode/Claude Opus for the Web UI port from a Studio project)
 */
package org.nuxeo.labs.hyland.content.intelligence.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Assert;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Ignore;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.nuxeo.ecm.automation.AutomationService;
import org.nuxeo.ecm.automation.OperationContext;
import org.nuxeo.ecm.automation.test.AutomationFeature;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.CoreSession;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.core.api.DocumentModelList;
import org.nuxeo.ecm.core.api.impl.DocumentModelListImpl;
import org.nuxeo.labs.hyland.content.intelligence.automation.discovery.CICKDAskQuestionForUIOp;
import org.nuxeo.labs.hyland.content.intelligence.automation.discovery.HylandKDGetAllAgentsOp;
import org.nuxeo.labs.hyland.content.intelligence.automation.discovery.HylandKDInvokeOp;
import org.nuxeo.labs.hyland.content.intelligence.automation.discovery.HylandKDStartConversationOp;
import org.nuxeo.labs.hyland.content.intelligence.automation.discovery.HylandKDContinueConversationOp;
import org.nuxeo.labs.hyland.content.intelligence.automation.discovery.HylandKDConversationFeedbackOp;
import org.nuxeo.labs.hyland.content.intelligence.service.discovery.HylandKDService;
import org.nuxeo.runtime.test.runner.Deploy;
import org.nuxeo.runtime.test.runner.Features;
import org.nuxeo.runtime.test.runner.FeaturesRunner;

@RunWith(FeaturesRunner.class)
@Features({ AutomationFeature.class, ConfigCheckerFeature.class })
@Deploy("nuxeo-hyland-content-intelligence-connector-core")
public class TestHylandKDOperations {

    private static final Logger log = LogManager.getLogger(TestHylandKDOperations.class);

    @Inject
    protected CoreSession session;

    @Inject
    protected AutomationService automationService;

    @Inject
    protected HylandKDService hylandKDService;

    protected String previousReadTimeout;

    @Before
    public void raiseReadTimeout() {
        previousReadTimeout = ConfigCheckerFeature.raiseReadTimeoutForKDConversations();
    }

    @After
    public void restoreReadTimeout() {
        ConfigCheckerFeature.restoreReadTimeout(previousReadTimeout);
    }

    @Ignore
    @Test
    public void testInvokeGetAllAgents() throws Exception {

        Assume.assumeTrue("No configuration parameters set => ignoring the test",
                ConfigCheckerFeature.hasDiscoveryClientInfo());

        OperationContext ctx = new OperationContext(session);

        Map<String, Object> params = new HashMap<>();
        params.put("httpMethod", "GET");
        params.put("endpoint", "/agent/agents");
        // No jsonPayload in this test

        Blob result = (Blob) automationService.run(ctx, HylandKDInvokeOp.ID, params);
        Assert.assertNotNull(result);

        JSONObject resultJson = new JSONObject(result.getString());
        // Chekc HTTP call
        int responseCode = resultJson.getInt("responseCode");
        assertEquals(200, responseCode);

        // Now check service results
        // For agent/agents, we receive an array
        JSONArray responseArr = resultJson.getJSONArray("response");
        assertNotNull(responseArr);
        assertTrue(responseArr.length() > 0);
    }

    @Ignore
    @Test
    public void shouldGetAllAgents() throws Exception {

        Assume.assumeTrue("No configuration parameters set => ignoring the test",
                ConfigCheckerFeature.hasDiscoveryClientInfo());

        OperationContext ctx = new OperationContext(session);

        Blob result = (Blob) automationService.run(ctx, HylandKDGetAllAgentsOp.ID);
        Assert.assertNotNull(result);

        JSONObject resultJson = new JSONObject(result.getString());
        // Chekc HTTP call
        int responseCode = resultJson.getInt("responseCode");
        assertEquals(200, responseCode);

        // Now check service results
        // For agent/agents, we receive an array
        JSONArray responseArr = resultJson.getJSONArray("response");
        assertNotNull(responseArr);
        assertTrue(responseArr.length() > 0);

    }

    /**
     * {@code CIC.KDAskQuestionForUI} starts a Knowledge Discovery conversation per question and sends its input
     * documents as {@code contextObjectIds}.
     * <p>
     * Asked without input, the answer references documents of the KD repository that do not exist in this test
     * repository, hence a {@code noReferencesMessage}. Asked with a document unknown to KD as context, the answer is
     * restricted to it, so KD references nothing and there is no {@code noReferencesMessage}: the second call fails
     * if the input documents do not reach Knowledge Discovery.
     *
     * @since 2025.25
     */
    @Test
    public void shouldAskQuestionForUIRestrictedToInputDocuments() throws Exception {

        Assume.assumeTrue("No configuration parameters set => ignoring the test",
                ConfigCheckerFeature.hasDiscoveryClientInfo());

        String agentId = ConfigCheckerFeature.getFixtureOrSkip(
                ConfigCheckerFeature.ENV_CIC_DISCOVERY_UNIT_TEST_AGENT_ID);
        String question = "What types of documents are available?";

        // 1. No input documents: no restriction
        JSONObject response = runAskQuestionForUI(agentId, question, null);
        assertEquals("Answered", response.getString("status"));
        assertTrue(StringUtils.isNotBlank(response.optString("answer")));
        assertEquals(0, response.getJSONArray("references").length());
        String noReferencesMessage = response.getString("noReferencesMessage");
        if (StringUtils.isBlank(noReferencesMessage)) {
            log.warn("shouldAskQuestionForUIRestrictedToInputDocuments - KD referenced no document:\n{}",
                    response.toString(2));
        }
        Assume.assumeTrue("KD referenced no document for this question => the restriction cannot be checked",
                StringUtils.isNotBlank(noReferencesMessage));

        // 2. Restricted to a document Knowledge Discovery does not know: nothing can be referenced
        DocumentModel doc = session.createDocumentModel("/", "kd-context-doc", "File");
        doc = session.createDocument(doc);
        session.save();
        response = runAskQuestionForUI(agentId, question, new DocumentModelListImpl(List.of(doc)));
        assertEquals("Answered", response.getString("status"));
        assertEquals(0, response.getJSONArray("references").length());
        assertEquals("The answer must not reference documents outside the input ones: " + response, "",
                response.getString("noReferencesMessage"));
    }

    protected JSONObject runAskQuestionForUI(String agentId, String question, DocumentModelList input)
            throws Exception {

        OperationContext ctx = new OperationContext(session);
        if (input != null) {
            ctx.setInput(input);
        }
        Map<String, Object> params = new HashMap<>();
        params.put("agentId", agentId);
        params.put("question", question);

        Blob result = (Blob) automationService.run(ctx, CICKDAskQuestionForUIOp.ID, params);
        assertNotNull(result);
        JSONObject resultJson = new JSONObject(result.getString());
        assertEquals("Unexpected response: " + resultJson, 200, resultJson.getInt("responseCode"));

        return resultJson.getJSONObject("response");
    }

    // ======================================================================
    // Conversation API operation tests
    // ======================================================================
    @Test
    public void shouldStartConversationOp() throws Exception {

        Assume.assumeTrue("No configuration parameters set => ignoring the test",
                ConfigCheckerFeature.hasDiscoveryClientInfo());

        String agentId = ConfigCheckerFeature.getFixtureOrSkip(
                ConfigCheckerFeature.ENV_CIC_DISCOVERY_UNIT_TEST_AGENT_ID);

        OperationContext ctx = new OperationContext(session);

        Map<String, Object> params = new HashMap<>();
        params.put("agentId", agentId);
        params.put("question", "What types of documents are available?");

        Blob result = (Blob) automationService.run(ctx, HylandKDStartConversationOp.ID, params);
        Assert.assertNotNull(result);

        JSONObject resultJson = new JSONObject(result.getString());

        int responseCode = resultJson.getInt("responseCode");
        if (responseCode == 200) {
            JSONObject response = resultJson.getJSONObject("response");

            // Check conversation metadata
            JSONObject conversation = response.getJSONObject("conversation");
            assertNotNull(conversation);
            String conversationId = conversation.getString("id");
            assertFalse(StringUtils.isBlank(conversationId));

            // Check first message
            JSONObject message = response.getJSONObject("message");
            assertNotNull(message);
            assertFalse(StringUtils.isBlank(message.getString("id")));
            assertFalse(StringUtils.isBlank(message.getString("answer")));
            assertEquals("Answered", message.getString("status"));
        }
    }

    @Test
    public void shouldContinueConversationOp() throws Exception {

        Assume.assumeTrue("No configuration parameters set => ignoring the test",
                ConfigCheckerFeature.hasDiscoveryClientInfo());

        String agentId = ConfigCheckerFeature.getFixtureOrSkip(
                ConfigCheckerFeature.ENV_CIC_DISCOVERY_UNIT_TEST_AGENT_ID);

        OperationContext ctx = new OperationContext(session);

        // 1. Start a conversation
        Map<String, Object> params = new HashMap<>();
        params.put("agentId", agentId);
        params.put("question", "What types of documents are available?");

        Blob result = (Blob) automationService.run(ctx, HylandKDStartConversationOp.ID, params);
        Assert.assertNotNull(result);

        JSONObject resultJson = new JSONObject(result.getString());
        Assume.assumeTrue("Could not start conversation", resultJson.getInt("responseCode") == 200);

        JSONObject response = resultJson.getJSONObject("response");
        String conversationId = response.getJSONObject("conversation").getString("id");
        String firstMessageId = response.getJSONObject("message").getString("id");

        // 2. Continue the conversation
        ctx = new OperationContext(session);
        params = new HashMap<>();
        params.put("agentId", agentId);
        params.put("conversationId", conversationId);
        params.put("question", "Can you tell me more about the first type?");

        result = (Blob) automationService.run(ctx, HylandKDContinueConversationOp.ID, params);
        Assert.assertNotNull(result);

        resultJson = new JSONObject(result.getString());
        int responseCode = resultJson.getInt("responseCode");
        if (responseCode == 200) {
            response = resultJson.getJSONObject("response");
            String followUpMessageId = response.getString("id");
            assertFalse(StringUtils.isBlank(followUpMessageId));
            assertFalse(firstMessageId.equals(followUpMessageId));
            assertFalse(StringUtils.isBlank(response.getString("answer")));
            assertEquals("Answered", response.getString("status"));
        }
    }

    @Test
    public void shouldSubmitConversationFeedbackOp() throws Exception {

        Assume.assumeTrue("No configuration parameters set => ignoring the test",
                ConfigCheckerFeature.hasDiscoveryClientInfo());

        String agentId = ConfigCheckerFeature.getFixtureOrSkip(
                ConfigCheckerFeature.ENV_CIC_DISCOVERY_UNIT_TEST_AGENT_ID);

        OperationContext ctx = new OperationContext(session);

        // 1. Start a conversation to get conversationId and messageId
        Map<String, Object> params = new HashMap<>();
        params.put("agentId", agentId);
        params.put("question", "What types of documents are available?");

        Blob result = (Blob) automationService.run(ctx, HylandKDStartConversationOp.ID, params);
        Assert.assertNotNull(result);

        JSONObject resultJson = new JSONObject(result.getString());
        Assume.assumeTrue("Could not start conversation", resultJson.getInt("responseCode") == 200);

        JSONObject response = resultJson.getJSONObject("response");
        String conversationId = response.getJSONObject("conversation").getString("id");
        String messageId = response.getJSONObject("message").getString("id");

        // 2. Submit feedback
        ctx = new OperationContext(session);
        params = new HashMap<>();
        params.put("agentId", agentId);
        params.put("conversationId", conversationId);
        params.put("messageId", messageId);
        params.put("feedback", "Good");

        result = (Blob) automationService.run(ctx, HylandKDConversationFeedbackOp.ID, params);
        Assert.assertNotNull(result);

        resultJson = new JSONObject(result.getString());
        int responseCode = resultJson.getInt("responseCode");
        assertTrue("Feedback submission failed with code " + responseCode,
                responseCode >= 200 && responseCode < 300);
    }
}
