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

import java.io.IOException;

import org.nuxeo.ecm.automation.core.annotations.Context;
import org.nuxeo.ecm.automation.core.annotations.Operation;
import org.nuxeo.ecm.automation.core.annotations.OperationMethod;
import org.nuxeo.ecm.automation.core.annotations.Param;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.Blobs;
import org.nuxeo.ecm.core.api.NuxeoException;
import org.nuxeo.labs.hyland.content.intelligence.http.ServiceCallResult;
import org.nuxeo.labs.hyland.content.intelligence.service.CICServiceConstants;
import org.nuxeo.labs.hyland.content.intelligence.service.ServicesUtils;
import org.nuxeo.labs.hyland.content.intelligence.service.datacuration.HylandDCService;

@Operation(id = HylandKECurateOp.ID, category = CICServiceConstants.OPERATION_CATEGORY,
        label = "CIC Data Curation on Blob", description = ""
        + "Invoke the Hyland Data Curation (DC) API to curate the blob. jsonOptions is optional, a JSON string"
        + " that will tune the result.(See DC documentation for details, limitation, etc.)."
        + " configName is the name of the XML configuration to use for authentication and baseUrl (if not passed, using"
        + " 'default')")
public class HylandKECurateOp {

    public static final String ID = "HylandKnowledgeEnrichment.Curate";

    @Context
    protected HylandDCService dcService;

    @Param(name = "configName", required = false)
    protected String configName;

    @Param(name = "jsonOptions", required = false)
    protected String jsonOptions;

    @OperationMethod
    public Blob run(Blob blob) {

        ServiceCallResult result;
        try {
            // DC, not KE: this operation lives in the enrichment package for historical reasons, but it calls the
            // Data Curation service.
            ServicesUtils.logCICCall(getClass(), CICServiceConstants.SERVICE_CODE_DC, "curate",
                    ServicesUtils.targetBlobs(1));
            result = dcService.curate(configName, blob, jsonOptions);
        } catch (IOException e) {
            throw new NuxeoException(e);
        }
        return Blobs.createJSONBlob(result.toJsonString());
    }

}
