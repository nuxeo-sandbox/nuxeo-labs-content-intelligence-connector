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

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.json.JSONArray;
import org.json.JSONObject;
import org.nuxeo.ecm.core.api.NuxeoException;
import org.nuxeo.labs.hyland.content.intelligence.authentication.AuthenticationToken;
import org.nuxeo.labs.hyland.content.intelligence.authentication.AuthenticationTokenDiscovery;
import org.nuxeo.labs.hyland.content.intelligence.http.ServiceCall;
import org.nuxeo.labs.hyland.content.intelligence.http.ServiceCallResult;
import org.nuxeo.labs.hyland.content.intelligence.service.AbstractCICServiceComponent;
import org.nuxeo.labs.hyland.content.intelligence.service.CICServiceConstants;
import org.nuxeo.labs.hyland.content.intelligence.service.ServicesUtils;
import org.nuxeo.runtime.api.Framework;
import org.nuxeo.runtime.model.ComponentContext;

/**
 * This class handles calls to Content Intelligence Knowledge Discovery service
 *
 * @since 2023
 */
public class HylandKDServiceImpl extends AbstractCICServiceComponent<KDDescriptor> implements HylandKDService {

    private static final Logger log = LogManager.getLogger(HylandKDServiceImpl.class);

    public static final String DISCOVERY_CLIENT_ID_PARAM = "nuxeo.hyland.cic.discovery.clientId";

    public static final String DISCOVERY_CLIENT_SECRET_PARAM = "nuxeo.hyland.cic.discovery.clientSecret";

    public static final String DISCOVERY_BASE_URL_PARAM = "nuxeo.hyland.cic.discovery.baseUrl";

    public static final String DISCOVERY_ENVIRONMENT_PARAM = "nuxeo.hyland.cic.discovery.environment";

    public static final String DISCOVERY_DEFAULT_SOURCEID_PARAM = "nuxeo.hyland.cic.discovery.default.sourceId";

    public static final String DISCOVERY_DEFAULT_AGENTID_PARAM = "nuxeo.hyland.cic.discovery.default.agentId";

    public static final String PULL_RESULTS_MAX_TRIES_PARAM = "nuxeo.hyland.cic.discovery.pullResultsMaxTries";

    public static final int PULL_RESULTS_MAX_TRIES_DEFAULT = 25;

    public static final String PULL_RESULTS_SLEEP_INTERVAL_PARAM =
            "nuxeo.hyland.cic.discovery.pullResultsSleepInterval";

    public static final int PULL_RESULTS_SLEEP_INTERVAL_DEFAULT = 5000;

    /**
     * Terminal value of the {@code responseCompleteness} field returned by {@code GET /qna/questions/{id}/answer}:
     * the question failed and no answer will come, so {@link #getAnswer} stops polling (compared ignoring case).
     *
     * @since 2025.24
     */
    public static final String RESPONSE_COMPLETENESS_ERROR = "Error";

    protected static Map<String, AuthenticationToken> discoveryAuthTokens = null;

    protected static String defaultSourceId;

    protected static String defaultAgentId;

    protected static int pullResultsMaxTries;

    protected static int pullResultsSleepIntervalMS;

    protected static ServiceCall serviceCall = new ServiceCall();

    // ====================> Extensions points
    protected static final String EXT_POINT_KD = "knowledgeDiscovery";

    public HylandKDServiceImpl() {
        initialize();
    }

    protected void initialize() {

        defaultSourceId = Framework.getProperty(DISCOVERY_DEFAULT_SOURCEID_PARAM);
        defaultAgentId = Framework.getProperty(DISCOVERY_DEFAULT_AGENTID_PARAM);
        pullResultsMaxTries = ServicesUtils.configParamToInt(PULL_RESULTS_MAX_TRIES_PARAM,
                PULL_RESULTS_MAX_TRIES_DEFAULT);
        pullResultsSleepIntervalMS = ServicesUtils.configParamToInt(PULL_RESULTS_SLEEP_INTERVAL_PARAM,
                PULL_RESULTS_SLEEP_INTERVAL_DEFAULT);

        // We don't want a WARN, this is an INFO
        String msg = "Startup configuration:\n  pullResultsMaxTries=" + pullResultsMaxTries;
        msg += "\n  pullResultsSleepIntervalMS=" + pullResultsSleepIntervalMS;
        msg += "\n  defaultSourceId=" + defaultSourceId;
        msg += "\n  defaultAgentId=" + defaultAgentId;
        ServicesUtils.forceLogInfo(this.getClass(), msg);

    }

    @Override
    public KDDescriptor getDescriptor(String configName) {
        return super.getDescriptor(configName);
    }

    protected String getToken(String configName) {
        return super.getToken(discoveryAuthTokens, configName);
    }

    @Override
    public String getDescriptorExtensionPoint() {
        return EXT_POINT_KD;
    }

    @Override
    public String getServiceLabel() {
        return HylandKDService.SERVICE_LABEL;
    }

    @Override
    public ServiceCallResult invokeDiscovery(String configName, String httpMethod, String endpoint,
            String jsonPayload) {
        return invokeDiscovery(configName, httpMethod, endpoint, jsonPayload, null);
    }

    @Override
    public ServiceCallResult invokeDiscovery(String configName, String httpMethod, String endpoint, String jsonPayload,
            Map<String, String> extraHeaders) {

        ServiceCallResult result = null;

        // Get auth token
        String bearer = getToken(configName);
        if (StringUtils.isBlank(bearer)) {
            throw new NuxeoException("No authentication info for calling the Knowledge Discovery service.");
        }

        // URL/endpoint
        KDDescriptor config = getDescriptorOrThrow(configName);
        String targetUrl = config.getBaseUrl();
        if (!endpoint.startsWith("/")) {
            targetUrl += "/";
        }
        targetUrl += endpoint;

        /*
         * Gated by nuxeo.hyland.cic.moreLogs: this dumps the full payload, which includes the questions asked by
         * end users. It used to depend on the INFO level only, so raising the org.nuxeo loggers to INFO (WARN by
         * default) dumped every question in the server logs.
         */
        if (ServicesUtils.isMoreLogs()) {
            StringBuilder sb = new StringBuilder("HylandKDServiceImpl#invokeDiscovery:");
            sb.append("\n  configName: ").append(StringUtils.isBlank(configName) ? "default" : configName);
            sb.append("\n  httpMethod: ").append(httpMethod);
            sb.append("\n  targetUrl: ").append(targetUrl);
            sb.append("\n  jsonPayload: ").append(jsonPayload);
            sb.append("\n  extraHeaders: ").append(extraHeaders);

            ServicesUtils.forceLogInfo(getClass(), sb.toString());
        }

        // Headers
        Map<String, String> headers = new HashMap<>();
        headers.put("Accept", "*/*");
        headers.put("Authorization", "Bearer " + bearer);
        headers.put("Content-Type", "application/json");
        // More specific Discovery
        headers.put("Hxp-Environment", config.getEnvironment());
        headers.put("Hxp-App", "hxai-discovery");

        // Extra headers
        if (extraHeaders != null && extraHeaders.size() > 0) {
            for (String headerName : extraHeaders.keySet()) {
                headers.put(headerName, extraHeaders.get(headerName));
            }
        }

        // Run
        httpMethod = httpMethod.toUpperCase();
        switch (httpMethod) {
        case "GET":
            result = serviceCall.get(targetUrl, headers);
            break;

        case "POST":
            result = serviceCall.post(targetUrl, headers, jsonPayload);
            break;

        case "PUT":
            result = serviceCall.put(targetUrl, headers, jsonPayload);
            break;

        default:
            throw new NuxeoException("Only GET, POST and PUT are supported.");
        }

        return result;
    }

    // ======================================================================
    // ======================================================================
    // Utility/Specialized methods
    // ======================================================================
    // ======================================================================
    @Override
    public ServiceCallResult getAllAgents(String configName, Map<String, String> extraHeaders) {

        ServiceCallResult result = invokeDiscovery(configName, "GET", "/agent/agents", null, extraHeaders);

        return result;
    }

    @Override
    public ServiceCallResult askQuestion(String configName, String agentId, String question,
            List<String> contextObjectIds, String extraPayloadJsonStr, Map<String, String> extraHeaders) {

        ServiceCallResult result = null;

        // 1. Get an agent (we use any agent here)
        if (StringUtils.isBlank(agentId)) {
            agentId = defaultAgentId;
        }
        if (StringUtils.isBlank(agentId)) {
            throw new NuxeoException("No agentId");
        }

        // 2. Call service with this agent
        String endPoint = "/agent/agents/" + ServicesUtils.encodePathSegment(agentId) + "/questions";
        JSONObject payload = new JSONObject();
        payload.put("question", question);
        JSONArray contextObjectIdsArray = new JSONArray(contextObjectIds);
        payload.put("contextObjectIds", contextObjectIdsArray);

        if (StringUtils.isNotBlank(extraPayloadJsonStr)) {
            JSONObject extraJson = new JSONObject(extraPayloadJsonStr);
            Iterator<String> keys = extraJson.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                payload.put(key, extraJson.get(key));
            }
        }

        result = invokeDiscovery(configName, "POST", endPoint, payload.toString(), extraHeaders);

        return result;
    }

    @Override
    public ServiceCallResult getAnswer(String configName, String questionId, Map<String, String> extraHeaders) {

        ServiceCallResult result = null;

        // Get the answer. This is a loop-pull. For now, we hard code the tries
        String endPoint = "/qna/questions/" + ServicesUtils.encodePathSegment(questionId) + "/answer";
        int count = 0;
        JSONObject response;
        // Set as soon as the loop must stop, either because the answer is complete or because retrying is
        // pointless. Named "done" rather than "gotIt": a definitive error also ends the loop, without an answer.
        boolean done = false;
        int lastResponseCode = 0;
        while (!done && count < pullResultsMaxTries) {
            count += 1;

            if (count == pullResultsMaxTries) {
                log.warn("getAnswer() for question {} is taking time. This is the last try, {}/{} (Last responseCode"
                        + " {}).",
                        questionId, count, pullResultsMaxTries, lastResponseCode);
            } else if (count == 5 || (count > 5 && (count - 5) % 2 == 0)) {
                log.warn("getAnswer() for question {}, call {}/{} (Last responseCode {}).",
                        questionId, count, pullResultsMaxTries, lastResponseCode);
            }

            result = invokeDiscovery(configName, "GET", endPoint, null, extraHeaders);
            lastResponseCode = result.getResponseCode();
            // We need a 200
            if (!result.callResponseOK()) {
                /*
                 * A 404 right after the question was asked is expected: the answer resource does not exist yet,
                 * so we keep polling. Any other failure is definitive and there is no point waiting for the full
                 * number of attempts.
                 */
                if (result.callFailed() && lastResponseCode != 404) {
                    log.error("getAnswer() for question {} failed with response code {}, giving up.", questionId,
                            lastResponseCode);
                    done = true;
                }
            } else {
                response = result.getResponseAsJSONObject();
                // When asked too quickly, we can get a 200 OK with a null answer.
                // In this case, response.getString("answer") throws an error
                String answer = response.optString("answer", null);
                String responseCompleteness = response.optString("responseCompleteness", "");
                if (RESPONSE_COMPLETENESS_ERROR.equalsIgnoreCase(responseCompleteness)) {
                    // Terminal: KD does not turn an "Error" into an answer, waiting for all the attempts is useless.
                    log.error("getAnswer() for question {}: Knowledge Discovery reports responseCompleteness \"{}\","
                            + " giving up.", questionId, responseCompleteness);
                    done = true;
                } else {
                    done = StringUtils.isNotBlank(answer) && "complete".equalsIgnoreCase(responseCompleteness);
                }
            }

            // Only wait when another attempt will actually follow.
            if (!done && count < pullResultsMaxTries) {
                sleepBetweenPullAttempts();
            }
        }

        return result;
    }

    /**
     * Sleep between Discovery polling attempts. If the thread is interrupted, the interrupt status is restored
     * and the polling loop is aborted by wrapping the cause in a {@link NuxeoException}.
     *
     * @since 2025.16
     */
    protected void sleepBetweenPullAttempts() {
        try {
            Thread.sleep(pullResultsSleepIntervalMS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new NuxeoException("Interrupted while polling Knowledge Discovery results", e);
        }
    }

    @Override
    public ServiceCallResult askQuestionAndGetAnswer(String configName, String agentId, String question,
            List<String> contextObjectIds, String extraPayloadJsonStr, Map<String, String> extraHeaders) {

        ServiceCallResult result = null;

        // 1. Ask the question
        result = askQuestion(configName, agentId, question, contextObjectIds, extraPayloadJsonStr, extraHeaders);
        if (result.getResponseCode() != 202) {
            return result;
        }
        JSONObject response = result.getResponseAsJSONObject();
        String questionId = response.getString("questionId");

        // 2. Pull the answer
        result = getAnswer(configName, questionId, extraHeaders);

        return result;
    }

    // ======================================================================
    // ======================================================================
    // Service Configuration
    // ======================================================================
    // ======================================================================
    @Override
    public List<String> getContribNames() {
        return super.getContribNames();
    }

    @Override
    public KDDescriptor getKDDescriptor(String configName) {
        return super.getDescriptor(configName);
    }

    // ======================================================================
    // ======================================================================
    // Conversation API
    // ======================================================================
    // ======================================================================
    // Possible values for status: Unspecified, Submitted, Answered, Error, Blocked
    @Override
    public ServiceCallResult startConversation(String configName, String agentId, String question,
            String dynamicFilterJsonStr, Map<String, String> extraHeaders) {

        if (StringUtils.isBlank(agentId)) {
            agentId = defaultAgentId;
        }
        if (StringUtils.isBlank(agentId)) {
            throw new NuxeoException("No agentId");
        }

        String endPoint = "/qna/agents/" + ServicesUtils.encodePathSegment(agentId) + "/conversations";

        JSONObject payload = new JSONObject();
        payload.put("question", question);
        if (StringUtils.isNotBlank(dynamicFilterJsonStr)) {
            payload.put("dynamicFilter", new JSONObject(dynamicFilterJsonStr));
        } else {
            payload.put("dynamicFilter", JSONObject.NULL);
        }

        return invokeDiscovery(configName, "POST", endPoint, payload.toString(), extraHeaders);
    }

    @Override
    public ServiceCallResult continueConversation(String configName, String agentId, String conversationId,
            String question, String dynamicFilterJsonStr, Map<String, String> extraHeaders) {

        if (StringUtils.isBlank(agentId)) {
            agentId = defaultAgentId;
        }
        if (StringUtils.isBlank(agentId)) {
            throw new NuxeoException("No agentId");
        }
        if (StringUtils.isBlank(conversationId)) {
            throw new NuxeoException("No conversationId");
        }

        String endPoint = "/qna/agents/" + ServicesUtils.encodePathSegment(agentId) + "/conversations/"
                + ServicesUtils.encodePathSegment(conversationId) + "/messages";

        JSONObject payload = new JSONObject();
        payload.put("question", question);
        if (StringUtils.isNotBlank(dynamicFilterJsonStr)) {
            payload.put("dynamicFilter", new JSONObject(dynamicFilterJsonStr));
        } else {
            payload.put("dynamicFilter", JSONObject.NULL);
        }

        return invokeDiscovery(configName, "POST", endPoint, payload.toString(), extraHeaders);
    }

    @Override
    public ServiceCallResult submitConversationFeedback(String configName, String agentId, String conversationId,
            String messageId, String feedback, Map<String, String> extraHeaders) {

        if (StringUtils.isBlank(agentId)) {
            agentId = defaultAgentId;
        }
        if (StringUtils.isBlank(agentId)) {
            throw new NuxeoException("No agentId");
        }
        if (StringUtils.isBlank(conversationId)) {
            throw new NuxeoException("No conversationId");
        }
        if (StringUtils.isBlank(messageId)) {
            throw new NuxeoException("No messageId");
        }
        if (StringUtils.isBlank(feedback)) {
            throw new NuxeoException("No feedback value");
        }

        String endPoint = "/qna/agents/" + ServicesUtils.encodePathSegment(agentId) + "/conversations/"
                + ServicesUtils.encodePathSegment(conversationId) + "/messages/"
                + ServicesUtils.encodePathSegment(messageId) + "/feedback";

        JSONObject payload = new JSONObject();
        payload.put("feedback", feedback);

        return invokeDiscovery(configName, "POST", endPoint, payload.toString(), extraHeaders);
    }

    /**
     * Start the component. This method is called after all the components were resolved and activated
     *
     * @param context the component context. Use it to get the current bundle context
     */
    @Override
    public void start(ComponentContext context) {

        discoveryAuthTokens = initAuthTokens(
                desc -> new AuthenticationTokenDiscovery(
                        desc.getAuthenticationBaseUrl() + CICServiceConstants.AUTH_ENDPOINT,
                desc.getAuthenticationTokenParams(), desc.getName()));
    }

    /**
     * Stop the component.
     *
     * @param context the component context. Use it to get the current bundle context
     */
    @Override
    public void stop(ComponentContext context) throws InterruptedException {

        // Drop the cached tokens: they must not outlive the component (hot reload, shutdown).
        discoveryAuthTokens = null;
    }
}
