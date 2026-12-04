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
import java.util.TreeMap;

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

    /**
     * Configuration parameter of the {@code <hxpApp>} field of the {@code default} contribution: the value of the
     * {@code Hxp-App} header sent on every Knowledge Discovery call.
     *
     * @since 2025.25
     */
    public static final String DISCOVERY_HXP_APP_PARAM = "nuxeo.hyland.cic.discovery.hxpApp";

    /**
     * {@code Hxp-App} value used when the configuration does not set one: the legacy Knowledge Discovery application
     * key. ECE-powered Knowledge Discovery expects {@code cin-ece-kd} (with the {@code hxp} token scope).
     *
     * @since 2025.25
     */
    public static final String HXP_APP_DEFAULT = "hxai-discovery";

    /**
     * @since 2025.25
     */
    public static final String HXP_APP_HEADER = "Hxp-App";

    protected static Map<String, AuthenticationToken> discoveryAuthTokens = null;

    protected static String defaultSourceId;

    protected static String defaultAgentId;

    protected static ServiceCall serviceCall = new ServiceCall();

    // ====================> Extensions points
    protected static final String EXT_POINT_KD = "knowledgeDiscovery";

    public HylandKDServiceImpl() {
        initialize();
    }

    protected void initialize() {

        defaultSourceId = Framework.getProperty(DISCOVERY_DEFAULT_SOURCEID_PARAM);
        defaultAgentId = Framework.getProperty(DISCOVERY_DEFAULT_AGENTID_PARAM);

        // We don't want a WARN, this is an INFO
        String msg = "Startup configuration:";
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
            sb.append("\n  hxpApp: ").append(StringUtils.defaultIfBlank(config.getHxpApp(), HXP_APP_DEFAULT));

            ServicesUtils.forceLogInfo(getClass(), sb.toString());
        }

        // Headers
        Map<String, String> headers = buildHeaders(bearer, config.getEnvironment(), config.getHxpApp(), extraHeaders);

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

    /**
     * Builds the headers of a Knowledge Discovery call.
     * <p>
     * {@code Hxp-App} is the configured value, or {@link #HXP_APP_DEFAULT} when blank: a copy of the
     * {@code default} contribution made before 2025.25 has no {@code <hxpApp>}, and after a Hot Reload it is the
     * only contribution left (see the README, "Overriding an existing contribution").
     * <p>
     * {@code extraHeaders} override the computed headers whatever the case of their names. HTTP header names are
     * case-insensitive and {@code HttpURLConnection.setRequestProperty} replaces case-insensitively, so with a
     * case-sensitive map, {@code "hxp-app"} and {@code "Hxp-App"} were both sent to it, in hash order, and either
     * one could win.
     *
     * @since 2025.25
     */
    public static Map<String, String> buildHeaders(String bearer, String environment, String hxpApp,
            Map<String, String> extraHeaders) {

        Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.put("Accept", "*/*");
        headers.put("Authorization", "Bearer " + bearer);
        headers.put("Content-Type", "application/json");
        // More specific Discovery
        headers.put("Hxp-Environment", environment);
        headers.put(HXP_APP_HEADER, StringUtils.defaultIfBlank(hxpApp, HXP_APP_DEFAULT));

        if (extraHeaders != null) {
            headers.putAll(extraHeaders);
        }

        return headers;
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
            List<String> contextObjectIds, String dynamicFilterJsonStr, Map<String, String> extraHeaders) {

        if (StringUtils.isBlank(agentId)) {
            agentId = defaultAgentId;
        }
        if (StringUtils.isBlank(agentId)) {
            throw new NuxeoException("No agentId");
        }

        String endPoint = "/qna/agents/" + ServicesUtils.encodePathSegment(agentId) + "/conversations";

        JSONObject payload = buildConversationPayload(question, contextObjectIds, dynamicFilterJsonStr);

        return invokeDiscovery(configName, "POST", endPoint, payload.toString(), extraHeaders);
    }

    @Override
    public ServiceCallResult continueConversation(String configName, String agentId, String conversationId,
            String question, List<String> contextObjectIds, String dynamicFilterJsonStr,
            Map<String, String> extraHeaders) {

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

        JSONObject payload = buildConversationPayload(question, contextObjectIds, dynamicFilterJsonStr);

        return invokeDiscovery(configName, "POST", endPoint, payload.toString(), extraHeaders);
    }

    /**
     * Builds the payload of the start/continue conversation calls.
     * <p>
     * {@code contextObjectIds} is only added when it holds at least one non-blank id. Knowledge Discovery rejects
     * {@code "contextObjectIds": null} with a 400 ("The ContextObjectIds field is required"), although its own
     * examples send it, while an absent field or an empty array means "no restriction".
     *
     * @since 2025.25
     */
    public static JSONObject buildConversationPayload(String question, List<String> contextObjectIds,
            String dynamicFilterJsonStr) {

        JSONObject payload = new JSONObject();
        payload.put("question", question);

        if (contextObjectIds != null) {
            JSONArray ids = new JSONArray();
            contextObjectIds.stream().filter(StringUtils::isNotBlank).forEach(ids::put);
            if (!ids.isEmpty()) {
                payload.put("contextObjectIds", ids);
            }
        }

        if (StringUtils.isNotBlank(dynamicFilterJsonStr)) {
            payload.put("dynamicFilter", new JSONObject(dynamicFilterJsonStr));
        } else {
            payload.put("dynamicFilter", JSONObject.NULL);
        }

        return payload;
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
