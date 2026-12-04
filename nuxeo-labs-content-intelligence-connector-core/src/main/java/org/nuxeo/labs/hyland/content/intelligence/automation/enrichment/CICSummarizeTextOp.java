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
import org.nuxeo.ecm.core.api.CoreSession;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.core.api.DocumentModelList;
import org.nuxeo.labs.hyland.content.intelligence.service.CICServiceConstants;
import org.nuxeo.labs.hyland.content.intelligence.service.enrichment.CICEnrichmentHelper;
import org.nuxeo.runtime.api.Framework;

/**
 * Generates a textual summary for the document's text blob and stores it in the {@code CICSummary}
 * facet ({@code cic_summary:summary}).
 *
 * @since 2025.18
 */
@Operation(id = CICSummarizeTextOp.ID, category = CICServiceConstants.OPERATION_CATEGORY,
        label = "CIC: Summarize Text", description = ""
        + "Calls Hyland Knowledge Enrichment textSummarization on the document's text blob (default xpath:"
        + " file:content)"
        + " and writes the result in the cic_summary:summary field (CICSummary facet is added when needed)."
        + " On error, populates the cic_error schema (CICError facet)."
        + " saveDocument controls whether the document is saved.")
public class CICSummarizeTextOp extends AbstractCICTextEnrichmentOp {

    public static final String ID = "CIC.SummarizeText";

    @Context
    protected CoreSession session;

    @Param(name = "configName", required = false)
    protected String configName;

    @Param(name = "xpath", required = false)
    protected String xpathParam;

    @Param(name = "instructionsV2JsonStr", required = false)
    protected String instructionsV2JsonStr;

    // Boolean, not boolean: null means "not passed", which must not trigger the async saveDocument WARN
    @Param(name = "saveDocument", required = false, values = "false")
    protected Boolean saveDocument;

    /**
     * Batch size used when the operation is invoked with a {@link DocumentModelList} input.
     * Values {@code <= 0} fall back to the configured default
     * ({@code nuxeo.hyland.cic.enrichment.batchSize} / 10).
     *
     * @since 2025.16
     */
    @Param(name = "batchSize", required = false, values = "0")
    protected int batchSize = 0;

    /**
     * When {@code true}, schedule as a background {@link CICEnrichmentWork} and return the input
     * unchanged. {@code saveDocument} is forced to {@code true} inside the Work.
     *
     * @since 2025.16
     */
    @Param(name = "runAsynchronously", required = false, values = "false")
    protected boolean runAsynchronously = false;

    @OperationMethod
    public DocumentModel run(DocumentModel doc) {
        this.xpath = xpathParam;
        if (runAsynchronously) {
            scheduleAsyncForDocument(session, doc, buildParamsJson());
            return doc;
        }
        return runForDocument(session, doc, configName, instructionsV2JsonStr,
                Boolean.TRUE.equals(saveDocument));
    }

    @OperationMethod
    public DocumentModelList run(DocumentModelList docs) {
        this.xpath = xpathParam;
        if (runAsynchronously) {
            scheduleAsyncForDocuments(session, docs, buildParamsJson());
            return docs;
        }
        return runForDocuments(session, docs, configName, instructionsV2JsonStr,
                Boolean.TRUE.equals(saveDocument), batchSize);
    }

    protected org.json.JSONObject buildParamsJson() {
        org.json.JSONObject json = baseParamsJson(configName, instructionsV2JsonStr, saveDocument, batchSize);
        if (xpathParam != null) {
            json.put("xpath", xpathParam);
        }
        return json;
    }

    @Override
    public String getActionName() {
        return "textSummarization";
    }

    @Override
    protected String getResultKey() {
        return "textSummary";
    }

    @Override
    protected void applyResult(DocumentModel doc, Object actionResult) {
        CICEnrichmentHelper helper = Framework.getService(CICEnrichmentHelper.class);
        helper.writeSummary(doc, actionResult == null ? null : String.valueOf(actionResult));
    }

}
