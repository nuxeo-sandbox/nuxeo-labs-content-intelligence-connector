/*
 * (C) Copyright 2025 Hyland (http://hyland.com/)  and others.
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
package org.nuxeo.labs.hyland.content.intelligence.automation.discovery;

import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.nuxeo.ecm.automation.core.annotations.Operation;
import org.nuxeo.ecm.automation.core.annotations.OperationMethod;
import org.nuxeo.ecm.automation.core.annotations.Param;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.Blobs;
import org.nuxeo.labs.hyland.content.intelligence.http.ServiceCallResult;
import org.nuxeo.labs.hyland.content.intelligence.service.CICServiceConstants;

/**
 * Deprecated: Knowledge Discovery deprecated the single-shot question flow this operation relied on
 * ({@code POST /agent/agents/{id}/questions}, then polling {@code GET /qna/questions/{id}/answer}).
 * <p>
 * The operation is kept, with its ID and its parameters (all optional now), so that existing Studio chains and
 * scripts do not fail to load or to start. It never calls Content Intelligence: it returns a JSON blob whose
 * {@code responseCode} is {@link #RESPONSE_CODE_GONE} and whose {@code responseMessage} explains how to migrate to
 * {@code HylandKnowledgeDiscovery.startConversation}, which accepts the same {@code agentId}, {@code question} and
 * {@code contextObjectIdsJsonArrayStr} parameters.
 *
 * @since 2025.16 (note: not properly tracked, exact first-release version unknown)
 * @deprecated since 2025.25, use {@link HylandKDStartConversationOp}
 */
@Deprecated(since = "2025.25")
@Operation(id = HylandKDAskQuestionAndGetAnswerOp.ID, category = CICServiceConstants.OPERATION_CATEGORY,
        label = "Ask Question and Get Answer (deprecated)", deprecatedSince = "2025.25", description = ""
        + "DEPRECATED: Knowledge Discovery deprecated the single-shot question API this operation used."
        + " The operation no longer calls the service: it always returns a JSON blob with responseCode 410 and a"
        + " responseMessage explaining how to migrate."
        + " Use HylandKnowledgeDiscovery.startConversation instead: it accepts the same agentId, question and"
        + " contextObjectIdsJsonArrayStr parameters, returns the answer synchronously (no polling), in"
        + " response.message.answer.")
public class HylandKDAskQuestionAndGetAnswerOp {

    private static final Logger log = LogManager.getLogger(HylandKDAskQuestionAndGetAnswerOp.class);

    public static final String ID = "HylandKnowledgeDiscovery.askQuestionAndGetAnswer";

    /**
     * HTTP 410 Gone: the resource is no longer available and will not be again.
     *
     * @since 2025.25
     */
    public static final int RESPONSE_CODE_GONE = 410;

    /**
     * @since 2025.25
     */
    public static final String DEPRECATION_MESSAGE = ID + " is deprecated and no longer calls Knowledge"
            + " Discovery, which deprecated its single-shot question API. Use"
            + " HylandKnowledgeDiscovery.startConversation instead: same agentId, question and"
            + " contextObjectIdsJsonArrayStr parameters, the answer is returned synchronously in"
            + " response.message.answer.";

    // Logged once per server run: a deprecated op called from an event handler would otherwise flood the logs.
    protected static final AtomicBoolean DEPRECATION_LOGGED = new AtomicBoolean(false);

    // The parameters are kept, all optional, so that existing chains passing them keep loading and running.
    @Param(name = "agentId", required = false)
    protected String agentId;

    @Param(name = "question", required = false)
    protected String question;

    @Param(name = "contextObjectIdsJsonArrayStr", required = false)
    protected String contextObjectIdsJsonArrayStr;

    @Param(name = "extraPayloadJsonStr", required = false)
    protected String extraPayloadJsonStr;

    @Param(name = "extraHeadersJsonStr", required = false)
    protected String extraHeadersJsonStr;

    @Param(name = "configName", required = false)
    protected String configName;

    @OperationMethod
    public Blob run() {

        if (DEPRECATION_LOGGED.compareAndSet(false, true)) {
            log.warn(DEPRECATION_MESSAGE);
        }

        ServiceCallResult result = new ServiceCallResult(null, RESPONSE_CODE_GONE, DEPRECATION_MESSAGE);

        return Blobs.createJSONBlob(result.toJsonString());
    }

}
