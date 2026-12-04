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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.nuxeo.ecm.automation.core.annotations.Context;
import org.nuxeo.ecm.automation.core.annotations.Operation;
import org.nuxeo.ecm.automation.core.annotations.OperationMethod;
import org.nuxeo.ecm.automation.core.annotations.Param;
import org.nuxeo.ecm.automation.core.util.BlobList;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.Blobs;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.core.api.DocumentModelList;
import org.nuxeo.ecm.core.api.NuxeoException;
import org.nuxeo.labs.hyland.content.intelligence.ContentToProcess;
import org.nuxeo.labs.hyland.content.intelligence.http.ServiceCallResult;
import org.nuxeo.labs.hyland.content.intelligence.service.CICServiceConstants;
import org.nuxeo.labs.hyland.content.intelligence.service.ServicesUtils;
import org.nuxeo.labs.hyland.content.intelligence.service.enrichment.HylandKEService;

@Operation(id = HylandKEEnrichSeveralOp.ID, category = CICServiceConstants.OPERATION_CATEGORY,
        label = "CIC Knowledge Enrichement on Blobs or documents", description = ""
        + "Invoke the Hyland Knowledge Enrichment (KE) API to enrich the input documents/blobs. actions is a list of"
        + " actions to process"
        + " (imageDescription, imageEmbeddings, …), classes a list of values to be used for classification,"
        + " and similarValues is used for metadata endpoint. (See KE documentation for details, limitation, etc.)"
        + " If input is Documents, use xpath to tell the operation where to find the blobs."
        + " To map the 'objectKey' returned by the service with your blobs, use the sourceIds param (comma separated"
        + " list of unique valued)."
        + " If input is a list od Documents and sourceIds is not passed, then we use the document UUIDs as 'sourceId'. "
        + " See the documentation for details."
        + " configName is the name of the XML configuration to use for authentication and baseUrl (if not passed, using"
        + " 'default')."
        + " instructionsV2JsonStr lets you pass instructions as an object of objects, one per action"
        + " (see plugin doc for details.)")
public class HylandKEEnrichSeveralOp {

    public static final String ID = "HylandKnowledgeEnrichment.EnrichSeveral";

    private static final Logger LOG = LogManager.getLogger(HylandKEEnrichSeveralOp.class);

    @Context
    protected HylandKEService keService;

    @Param(name = "actions", required = true)
    protected String actions;

    @Param(name = "classes", required = false)
    protected String classes;

    @Param(name = "similarMetadataJsonArrayStr", required = false)
    protected String similarMetadataJsonArrayStr;

    @Param(name = "extraJsonPayloadStr", required = false)
    protected String extraJsonPayloadStr = null;

    @Param(name = "instructionsV2JsonStr", required = false)
    protected String instructionsV2JsonStr = null;

    @Param(name = "xpath", required = false)
    protected String xpath = "file:content";

    @Param(name = "sourceIds", required = false)
    protected String sourceIds;

    @Param(name = "configName", required = false)
    protected String configName;

    /*
     * Description of the input used by the "moreLogs" trace. run(DocumentModelList) delegates to run(BlobList), so
     * the log is emitted at the single place where the service is actually called. This field lets that single log
     * report "n documents" instead of "n blobs" when the caller passed documents.
     */
    protected String logTarget = null;

    @OperationMethod
    public Blob run(DocumentModelList docs) {

        BlobList blobs = new BlobList();
        List<String> ids = new ArrayList<>();
        boolean buildIds = StringUtils.isBlank(sourceIds);

        /*
         * Documents without a usable blob are skipped instead of aborting the whole call. Adding a null to the
         * BlobList used to reach the ContentToProcess constructor, which recognises neither a Blob nor a File and
         * threw IllegalArgumentException("Expecting Blob or File") — naming neither the document nor the xpath.
         */
        for (DocumentModel doc : docs) {
            Blob blob = getBlobOrNull(doc);
            if (blob == null) {
                LOG.warn("Document {} has no blob at xpath {}, skipped.", doc.getId(), xpath);
                continue;
            }
            blobs.add(blob);
            if (buildIds) {
                ids.add(doc.getId());
            }
        }

        if (buildIds) {
            sourceIds = String.join(",", ids);
        }

        logTarget = ServicesUtils.targetDocuments(blobs.size());

        return run(blobs);
    }

    /** Returns the blob at {@code xpath}, or {@code null} when the document has neither the schema nor a blob. */
    protected Blob getBlobOrNull(DocumentModel doc) {

        String path = StringUtils.isBlank(xpath) ? "file:content" : xpath;
        int colon = path.indexOf(':');
        if (colon > 0 && !doc.hasSchema(path.substring(0, colon))) {
            return null;
        }
        Object value = doc.getPropertyValue(path);
        return value instanceof Blob b ? b : null;
    }

    @OperationMethod
    public Blob run(BlobList blobs) {

        if (StringUtils.isBlank(sourceIds)) {
            throw new NuxeoException("sourceIds is required.");
        }

        List<String> sourceIdsArray = Arrays.stream(sourceIds.split(",")).map(String::trim).toList();
        if (sourceIdsArray.size() != blobs.size()) {
            throw new NuxeoException("The number od IDs in sourceIds is different than the number of blobs.");
        }

        @SuppressWarnings("rawtypes")
        List<ContentToProcess> contentToProcess = new ArrayList<>();
        int idx = -1;
        for (Blob blob : blobs) {
            idx += 1;
            ContentToProcess<Blob> oneContent = new ContentToProcess<Blob>(sourceIdsArray.get(idx), blob);
            contentToProcess.add(oneContent);
        }

        List<String> theActions = Arrays.stream(actions.split(",")).map(String::trim).toList();

        List<String> theClasses = null;
        if (StringUtils.isNotBlank(classes)) {
            theClasses = Arrays.stream(classes.split(",")).map(String::trim).toList();
        }

        extraJsonPayloadStr = ServicesUtils.addInstructionsToExtraPayload(instructionsV2JsonStr, extraJsonPayloadStr);

        ServiceCallResult result;
        try {
            ServicesUtils.logCICCall(getClass(), CICServiceConstants.SERVICE_CODE_KE, String.join(",", theActions),
                    logTarget != null ? logTarget : ServicesUtils.targetBlobs(blobs.size()));
            result = keService.enrich(configName, contentToProcess, theActions, theClasses, similarMetadataJsonArrayStr,
                    extraJsonPayloadStr);
        } catch (IOException e) {
            throw new NuxeoException(e);
        }
        return Blobs.createJSONBlob(result.toJsonString());
    }

}
