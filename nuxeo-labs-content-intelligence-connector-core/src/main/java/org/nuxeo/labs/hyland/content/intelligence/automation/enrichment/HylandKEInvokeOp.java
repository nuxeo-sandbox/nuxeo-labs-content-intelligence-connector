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
package org.nuxeo.labs.hyland.content.intelligence.automation.enrichment;

import org.nuxeo.ecm.automation.core.annotations.Context;
import org.nuxeo.ecm.automation.core.annotations.Operation;
import org.nuxeo.ecm.automation.core.annotations.OperationMethod;
import org.nuxeo.ecm.automation.core.annotations.Param;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.Blobs;
import org.nuxeo.labs.hyland.content.intelligence.http.ServiceCallResult;
import org.nuxeo.labs.hyland.content.intelligence.service.CICServiceConstants;
import org.nuxeo.labs.hyland.content.intelligence.service.ServicesUtils;
import org.nuxeo.labs.hyland.content.intelligence.service.enrichment.HylandKEService;

@Operation(id = HylandKEInvokeOp.ID, category = CICServiceConstants.OPERATION_CATEGORY,
        label = "Call Hyland Knowledge Enrichment Service", description = ""
        + "Invoke the Hyland Content Intelligence/Knowledge Enrichment API."
        + " Used for the low-level calls. (See Knowledge Enrichment API documentation for details)"
        + " configName is the name of the XML configuration to use for authentication and baseUrl (if not passed, using"
        + " 'default')")
public class HylandKEInvokeOp {

    public static final String ID = "HylandKnowledgeEnrichment.Invoke";

    @Context
    protected HylandKEService keService;

    @Param(name = "httpMethod", required = true)
    protected String httpMethod;

    @Param(name = "endpoint", required = true)
    protected String endpoint;

    @Param(name = "jsonPayload", required = false)
    protected String jsonPayload;

    @Param(name = "configName", required = false)
    protected String configName;

    @OperationMethod
    public Blob run() {
        // No action name here: this is the raw, low-level entry point, so we trace the HTTP method + endpoint.
        ServicesUtils.logCICCall(getClass(), CICServiceConstants.SERVICE_CODE_KE, null,
                httpMethod + " " + endpoint);
        ServiceCallResult result = keService.invokeEnrichment(configName, httpMethod, endpoint, jsonPayload);

        return Blobs.createJSONBlob(result.toJsonString());
    }

}
