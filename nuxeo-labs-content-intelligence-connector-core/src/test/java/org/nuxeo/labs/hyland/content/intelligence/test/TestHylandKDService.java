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
 *     Thibaud Arguillere (With the help of Opencode/Claude Opus for the Web UI port from a Studio project)
 */
package org.nuxeo.labs.hyland.content.intelligence.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.List;

import jakarta.inject.Inject;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.nuxeo.ecm.platform.test.PlatformFeature;
import org.nuxeo.labs.hyland.content.intelligence.automation.discovery.CICKDAskQuestionForUIOp;
import org.nuxeo.labs.hyland.content.intelligence.http.ServiceCallResult;
import org.nuxeo.labs.hyland.content.intelligence.service.discovery.HylandKDService;
import org.nuxeo.runtime.test.runner.Deploy;
import org.nuxeo.runtime.test.runner.Features;
import org.nuxeo.runtime.test.runner.FeaturesRunner;

@RunWith(FeaturesRunner.class)
@Features({ PlatformFeature.class, ConfigCheckerFeature.class })
@Deploy("nuxeo-hyland-content-intelligence-connector-core")
public class TestHylandKDService {

    private static final Logger log = LogManager.getLogger(TestHylandKDService.class);

    // A well-formed id that exists neither in Nuxeo nor in Knowledge Discovery.
    protected static final String UNKNOWN_DOC_ID = "00000000-0000-4000-8000-000000000000";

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

    @Test
    public void testServiceIsDeployed() {
        assertNotNull(hylandKDService);
    }

    @Test
    public void shouldGetAllAgentsWithLowLevelCall() {

        Assume.assumeTrue("No configuration parameters set => ignoring the test",
                ConfigCheckerFeature.hasDiscoveryClientInfo());

        ServiceCallResult result = hylandKDService.invokeDiscovery(null, "GET", "/agent/agents", null);
        assertNotNull(result);

        assertTrue(result.callResponseOK());

        JSONArray arr = result.getResponseAsJSONArray();
        assertNotNull(arr);
        assertTrue(arr.length() > 0);
    }

    @Test
    public void shouldGetAllAgentsWithHelper() {

        Assume.assumeTrue("No configuration parameters set => ignoring the test",
                ConfigCheckerFeature.hasDiscoveryClientInfo());

        ServiceCallResult result = hylandKDService.getAllAgents(null, null);
        assertNotNull(result);

        assertTrue(result.callResponseOK());

        JSONArray arr = result.getResponseAsJSONArray();
        assertNotNull(arr);
        assertTrue(arr.length() > 0);
    }

    // ======================================================================
    // Conversation API tests
    // ======================================================================
    @Test
    public void shouldStartConversation() {

        Assume.assumeTrue("No configuration parameters set => ignoring the test",
                ConfigCheckerFeature.hasDiscoveryClientInfo());

        String agentId = ConfigCheckerFeature.getFixtureOrSkip(
                ConfigCheckerFeature.ENV_CIC_DISCOVERY_UNIT_TEST_AGENT_ID);

        ServiceCallResult result = hylandKDService.startConversation(null, agentId,
                "What types of documents are available?", null, null);
        assertNotNull(result);

        if (result.callResponseOK()) {
            JSONObject response = result.getResponseAsJSONObject();

            // Check conversation metadata
            JSONObject conversation = response.getJSONObject("conversation");
            assertNotNull(conversation);
            String conversationId = conversation.getString("id");
            assertFalse(StringUtils.isBlank(conversationId));

            // Check first message
            JSONObject message = response.getJSONObject("message");
            assertNotNull(message);
            String messageId = message.getString("id");
            assertFalse(StringUtils.isBlank(messageId));
            String answer = message.getString("answer");
            assertFalse(StringUtils.isBlank(answer));
            assertEquals("Answered", message.getString("status"));
        } else {
            log.info("shouldStartConversation - unexpected response:\n{}", result.toJsonString(2));
        }
    }

    @Test
    public void shouldContinueConversation() {

        Assume.assumeTrue("No configuration parameters set => ignoring the test",
                ConfigCheckerFeature.hasDiscoveryClientInfo());

        String agentId = ConfigCheckerFeature.getFixtureOrSkip(
                ConfigCheckerFeature.ENV_CIC_DISCOVERY_UNIT_TEST_AGENT_ID);

        // 1. Start a conversation
        ServiceCallResult result = hylandKDService.startConversation(null, agentId,
                "What types of documents are available?", null, null);
        assertNotNull(result);
        Assume.assumeTrue("Could not start conversation", result.callResponseOK());

        JSONObject response = result.getResponseAsJSONObject();
        String conversationId = response.getJSONObject("conversation").getString("id");
        String firstMessageId = response.getJSONObject("message").getString("id");

        // 2. Continue the conversation with a follow-up question
        result = hylandKDService.continueConversation(null, agentId, conversationId,
                "Can you tell me more about the first type?", null, null);
        assertNotNull(result);

        if (result.callResponseOK()) {
            JSONObject followUpResponse = result.getResponseAsJSONObject();
            String followUpMessageId = followUpResponse.getString("id");
            assertFalse(StringUtils.isBlank(followUpMessageId));
            // The follow-up message should have a different ID
            assertFalse(firstMessageId.equals(followUpMessageId));

            String answer = followUpResponse.getString("answer");
            assertFalse(StringUtils.isBlank(answer));
            assertEquals("Answered", followUpResponse.getString("status"));
        } else {
            log.info("shouldContinueConversation - unexpected response:\n{}", result.toJsonString(2));
        }
    }

    @Test
    public void shouldSubmitConversationFeedback() {

        Assume.assumeTrue("No configuration parameters set => ignoring the test",
                ConfigCheckerFeature.hasDiscoveryClientInfo());

        String agentId = ConfigCheckerFeature.getFixtureOrSkip(
                ConfigCheckerFeature.ENV_CIC_DISCOVERY_UNIT_TEST_AGENT_ID);

        // 1. Start a conversation to get a conversationId and messageId
        ServiceCallResult result = hylandKDService.startConversation(null, agentId,
                "What types of documents are available?", null, null);
        assertNotNull(result);
        Assume.assumeTrue("Could not start conversation", result.callResponseOK());

        JSONObject response = result.getResponseAsJSONObject();
        String conversationId = response.getJSONObject("conversation").getString("id");
        String messageId = response.getJSONObject("message").getString("id");

        // 2. Submit feedback on the first message
        result = hylandKDService.submitConversationFeedback(null, agentId, conversationId,
                messageId, "Good", null);
        assertNotNull(result);
        assertTrue("Feedback submission failed with code " + result.getResponseCode(),
                result.callWasSuccesful());
    }

    /**
     * {@code contextObjectIds} restricts the answer to the given documents, on both start and continue. The ids
     * are the raw Nuxeo UUIDs: Knowledge Discovery finds nothing with the {@code <source>__<uuid>} documentId it
     * returns in its references (checked live, 2025.25), nor with an unknown id.
     *
     * @since 2025.25
     */
    @Test
    public void shouldRestrictConversationToContextObjectIds() {

        Assume.assumeTrue("No configuration parameters set => ignoring the test",
                ConfigCheckerFeature.hasDiscoveryClientInfo());

        String agentId = ConfigCheckerFeature.getFixtureOrSkip(
                ConfigCheckerFeature.ENV_CIC_DISCOVERY_UNIT_TEST_AGENT_ID);
        String question = "What types of documents are available?";

        // 1. Unrestricted, to pick a document known to Knowledge Discovery
        ServiceCallResult result = hylandKDService.startConversation(null, agentId, question, null, null, null);
        assertTrue("Unexpected response: " + result.toJsonString(), result.callResponseOK());
        List<String> referenced = CICKDAskQuestionForUIOp.extractReferencedDocIds(
                result.getResponseAsJSONObject().getJSONObject("message"));
        if (referenced.isEmpty()) {
            log.warn("shouldRestrictConversationToContextObjectIds - KD referenced no document:\n{}",
                    result.toJsonString(2));
        }
        Assume.assumeFalse("KD referenced no document for this question => nothing to restrict to",
                referenced.isEmpty());
        String docId = referenced.get(referenced.size() - 1);

        // 2. Restricted to that document: it is the only one referenced
        result = hylandKDService.startConversation(null, agentId, question, List.of(docId), null, null);
        assertTrue("Unexpected response: " + result.toJsonString(), result.callResponseOK());
        JSONObject response = result.getResponseAsJSONObject();
        JSONObject message = response.getJSONObject("message");
        assertEquals("Answered", message.getString("status"));
        assertEquals(List.of(docId), CICKDAskQuestionForUIOp.extractReferencedDocIds(message));

        // 3. Follow-up restricted to a document Knowledge Discovery does not know: nothing is referenced
        String conversationId = response.getJSONObject("conversation").getString("id");
        result = hylandKDService.continueConversation(null, agentId, conversationId,
                "Which other types of documents are available?", List.of(UNKNOWN_DOC_ID), null, null);
        assertTrue("Unexpected response: " + result.toJsonString(), result.callResponseOK());
        message = result.getResponseAsJSONObject();
        assertEquals("Answered", message.getString("status"));
        assertEquals("References outside the context: " + message, List.of(),
                CICKDAskQuestionForUIOp.extractReferencedDocIds(message));
    }

}
