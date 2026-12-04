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
package org.nuxeo.labs.hyland.content.intelligence.service.discovery;

import java.util.List;
import java.util.Map;

import org.nuxeo.labs.hyland.content.intelligence.http.ServiceCallResult;

public interface HylandKDService {

    public static final String SERVICE_LABEL = "Knowledge Discovery";

    /*
     * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * *
     * Main calls to KD
     * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * *
     */

    /**
     * Main call to KD, allowing for flexibility, typically when the API gralmmar changes (json payload changes, json
     * return changes)
     * extraHeaders, if not null, will override any header previously set by the method.
     * <br>
     * configName is the contribution to read for authentication and misc. If null or "", we use "default" (contributed
     * by the plugin and using config. parameters)
     *
     * @return the result of the call
     * @since 2023
     */
    public ServiceCallResult invokeDiscovery(String configName, String httpMethod, String endpoint, String jsonPayload,
            Map<String, String> extraHeaders);

    /**
     * Convenience method when no extra header is required. See
     * <code>ServiceCallResult invokeDiscovery(String httpMethod, String endpoint, String jsonPayload,
     * Map&lt;String, String&gt; extraHeaders)</code>
     * <br>
     * configName is the contribution to read for authentication and misc. If null or "", we use "default" (contributed
     * by the plugin and using config. parameters)
     *
     * @since 2023
     */
    public ServiceCallResult invokeDiscovery(String configName, String httpMethod, String endpoint, String jsonPayload);

    /*
     * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * *
     * Helper methods. Should use config. params as much as possible.
     * May break when the API changes (or endpoints)
     * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * *
     */
    /**
     * extraHeaders is optional
     * <br>
     * configName is the contribution to read for authentication and misc. If null or "", we use "default" (contributed
     * by the plugin and using config. parameters)
     *
     * @since 2025.16 (note: not properly tracked, exact first-release version unknown)
     */
    public ServiceCallResult getAllAgents(String configName, Map<String, String> extraHeaders);

    /*
     * The single-shot flow (askQuestion, getAnswer, askQuestionAndGetAnswer: POST /agent/agents/{id}/questions
     * then polling GET /qna/questions/{id}/answer) was removed in 2025.25: Knowledge Discovery deprecated it in
     * favor of the Conversation API. Starting a new conversation per question gives the same one-shot behavior,
     * synchronously, and still accepts contextObjectIds.
     */

    /**
     *
     * @return the list of contributions
     * @since 2023
     */
    public List<String> getContribNames();

    /**
     * Introspection
     */
    public KDDescriptor getKDDescriptor(String configName);

    /*
     * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * *
     * Conversation API
     * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * * *
     */

    /**
     * Start a new conversation with an agent. Sends the initial question and returns both the
     * conversation metadata (including the conversationId) and the first message (question + answer).
     * The answer is returned synchronously (no polling required).
     * <br>
     * Same as {@link #startConversation(String, String, String, List, String, Map)} with no
     * {@code contextObjectIds}.
     *
     * @since 2025
     */
    public default ServiceCallResult startConversation(String configName, String agentId, String question,
            String dynamicFilterJsonStr, Map<String, String> extraHeaders) {
        return startConversation(configName, agentId, question, null, dynamicFilterJsonStr, extraHeaders);
    }

    /**
     * Start a new conversation with an agent. Sends the initial question and returns both the
     * conversation metadata (including the conversationId) and the first message (question + answer).
     * The answer is returned synchronously (no polling required). Starting a new conversation per question is
     * the replacement for the removed single-shot question flow.
     * <br>
     * configName is the contribution to read for authentication and misc. If null or "", we use "default".
     *
     * @param configName the configuration contribution name
     * @param agentId the agent to converse with. If blank, uses the default agentId from configuration.
     * @param question the initial question to ask
     * @param contextObjectIds optional ids of the documents the answer must be restricted to: the Nuxeo document
     *            UUIDs as sent to Content Intelligence (not the {@code <source>__<uuid>} documentId returned in the
     *            references). Null or empty means no restriction.
     * @param dynamicFilterJsonStr optional JSON string for dynamic filter (can be null/blank)
     * @param extraHeaders optional extra headers to override defaults (can be null)
     * @return the result containing { conversation: { id, lastModified }, message: { id, answer, ... } }
     * @since 2025.25
     */
    public ServiceCallResult startConversation(String configName, String agentId, String question,
            List<String> contextObjectIds, String dynamicFilterJsonStr, Map<String, String> extraHeaders);

    /**
     * Same as {@link #continueConversation(String, String, String, String, List, String, Map)} with no
     * {@code contextObjectIds}.
     *
     * @since 2025
     */
    public default ServiceCallResult continueConversation(String configName, String agentId, String conversationId,
            String question, String dynamicFilterJsonStr, Map<String, String> extraHeaders) {
        return continueConversation(configName, agentId, conversationId, question, null, dynamicFilterJsonStr,
                extraHeaders);
    }

    /**
     * Continue an existing conversation by sending a follow-up question. The agent uses previous messages
     * in the conversation as context. Returns the new message (question + answer) synchronously.
     * <br>
     * configName is the contribution to read for authentication and misc. If null or "", we use "default".
     *
     * @param configName the configuration contribution name
     * @param agentId the agent to converse with. If blank, uses the default agentId from configuration.
     * @param conversationId the conversation to continue
     * @param question the follow-up question to ask
     * @param contextObjectIds optional ids of the documents the answer must be restricted to, see
     *            {@link #startConversation(String, String, String, List, String, Map)}. Applies to this message only.
     * @param dynamicFilterJsonStr optional JSON string for dynamic filter (can be null/blank)
     * @param extraHeaders optional extra headers to override defaults (can be null)
     * @return the result containing { id, answer, question, documentReferences, status, ... }
     * @since 2025.25
     */
    public ServiceCallResult continueConversation(String configName, String agentId, String conversationId,
            String question, List<String> contextObjectIds, String dynamicFilterJsonStr,
            Map<String, String> extraHeaders);

    /**
     * Submit feedback (Good, Bad, or Retry) for a specific message in a conversation.
     * <br>
     * configName is the contribution to read for authentication and misc. If null or "", we use "default".
     *
     * @param configName the configuration contribution name
     * @param agentId the agent that owns the conversation
     * @param conversationId the conversation containing the message
     * @param messageId the message to provide feedback on
     * @param feedback the feedback value: "Good", "Bad", or "Retry"
     * @param extraHeaders optional extra headers to override defaults (can be null)
     * @return the result of the feedback submission
     * @since 2025
     */
    public ServiceCallResult submitConversationFeedback(String configName, String agentId, String conversationId,
            String messageId, String feedback, Map<String, String> extraHeaders);

}
