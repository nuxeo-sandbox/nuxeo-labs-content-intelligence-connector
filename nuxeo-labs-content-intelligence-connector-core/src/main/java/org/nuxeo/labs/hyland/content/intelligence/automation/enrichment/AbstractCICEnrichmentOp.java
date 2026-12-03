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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.json.JSONArray;
import org.json.JSONObject;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.CoreSession;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.core.api.DocumentModelList;
import org.nuxeo.ecm.core.api.NuxeoException;
import org.nuxeo.ecm.core.api.NuxeoPrincipal;
import org.nuxeo.ecm.directory.Session;
import org.nuxeo.ecm.directory.api.DirectoryService;
import org.nuxeo.labs.hyland.content.intelligence.ContentToProcess;
import org.nuxeo.labs.hyland.content.intelligence.http.ServiceCallResult;
import org.nuxeo.labs.hyland.content.intelligence.service.CICServiceConstants;
import org.nuxeo.labs.hyland.content.intelligence.service.ServicesUtils;
import org.nuxeo.labs.hyland.content.intelligence.service.enrichment.CICEnrichmentHelper;
import org.nuxeo.labs.hyland.content.intelligence.service.enrichment.HylandKEService;
import org.nuxeo.ecm.core.work.api.WorkManager;
import org.nuxeo.runtime.api.Framework;
import org.nuxeo.runtime.api.login.LoginComponent;
import org.nuxeo.runtime.transaction.TransactionHelper;

/**
 * Common scaffolding for the {@code CIC.*} document operations.
 * <p>
 * Subclasses implement the action-specific bits (action name, blob acquisition, result writer)
 * via {@link #getActionName()}, {@link #getBlob(DocumentModel)}, and
 * {@link #applyResult(DocumentModel, Object)}. This base class handles:
 * <ul>
 * <li>Calling {@link HylandKEService#enrich} with the proper {@code extraJsonPayloadStr} (built from
 * {@code instructionsV2JsonStr} via {@link ServicesUtils#addInstructionsToExtraPayload}).</li>
 * <li>Recognising failures (non-200 response code, or {@code response.status != "SUCCESS"}, or an
 * action-level {@code error}) and recording them via
 * {@link HylandKEService#setCICError(DocumentModel, String, int, String, String, String)}. On
 * upstream failures the full {@link ServiceCallResult} envelope JSON (HTTP code, message, response
 * body, optional object key mapping) is stored in {@code cic_error:fullResponseJson} via
 * {@link ServiceCallResult#toJsonString()}.</li>
 * <li>Clearing any previous {@code CICError} when the call succeeds.</li>
 * <li>Optionally saving the document.</li>
 * </ul>
 *
 * @since 2025.18
 */
public abstract class AbstractCICEnrichmentOp {

    private static final Logger LOG = LogManager.getLogger(AbstractCICEnrichmentOp.class);

    /**
     * Outcome of a single CIC call (one document for the single-doc path; one batch for the
     * multi-doc path). Populated by the run methods and handed to the optional batch-completion
     * {@link Consumer} so callers (notably {@link CICEnrichmentWork}) can observe the result of
     * each KE call without re-deriving it from the document state.
     *
     * @since 2025.20
     */
    public static final class BatchOutcome {

        /** Document UIDs covered by this call (size 1 for single-doc, batch size for multi). */
        public final List<String> docIds;

        /**
         * Canonical CIC envelope as a JSON string, or a synthetic envelope when no real call was
         * made (e.g. document had no blob). Never {@code null}.
         */
        public final String responseEnvelopeJson;

        /** HTTP-style response code, or {@code 0} when no call was made. */
        public final int responseCode;

        /** {@code "SUCCESS"}, {@code "FAILURE"}, or {@code "NO_CALL"}. */
        public final String responseStatus;

        /** Zero-based batch index within the current Work (always 0 for single-doc). */
        public final int batchIndex;

        /** Total number of batches in the current Work (1 for single-doc). */
        public final int batchCount;

        public BatchOutcome(List<String> docIds, String responseEnvelopeJson, int responseCode,
                String responseStatus, int batchIndex, int batchCount) {
            this.docIds = List.copyOf(docIds);
            this.responseEnvelopeJson = responseEnvelopeJson == null ? "{}" : responseEnvelopeJson;
            this.responseCode = responseCode;
            this.responseStatus = responseStatus;
            this.batchIndex = batchIndex;
            this.batchCount = batchCount;
        }
    }

    /** No-op {@link BatchOutcome} consumer used by the legacy run-method overloads. */
    private static final Consumer<BatchOutcome> NOOP_BATCH_OUTCOME_CONSUMER = o -> {
    };

    /**
     * Returns the v2 action name (e.g. {@code "textSummarization"}).
     * <p>
     * Visibility was widened from {@code protected} to {@code public} so external callers (in
     * particular {@link CICEnrichmentWork} when populating
     * {@link CICEnrichmentEvents#CTX_ACTION_NAME}) can read the action name without reflection.
     *
     * @since 2025.20 (visibility change; method itself older)
     */
    public abstract String getActionName();

    /**
     * Returns the result key inside {@code response.results[0]} for this action
     * (e.g. {@code "textSummary"} for {@code textSummarization}).
     */
    protected abstract String getResultKey();

    /** Returns the blob to send to KE, or {@code null} to abort. */
    protected abstract Blob getBlob(DocumentModel doc);

    /**
     * Called when the action result is available. Implementations should write it on {@code doc}
     * (no save).
     *
     * @param doc           the input document
     * @param actionResult  the {@code response.results[0].<resultKey>.result} value (already
     *                      extracted by the base class)
     */
    protected abstract void applyResult(DocumentModel doc, Object actionResult);

    /**
     * Returns the optional {@code classes} list for classification. Default is {@code null}.
     * Override in classification ops.
     */
    protected List<String> getClasses() {
        return null;
    }

    /**
     * Returns the optional {@code kSimilarMetadata} JSON array string (KE v2
     * {@code textMetadataGeneration} / {@code imageMetadataGeneration} require at least one
     * example metadata object). Default is {@code null}. Override in the metadata generation ops
     * to provide a sensible generic default. Real-world usage typically requires a use-case
     * specific override (custom Automation chain or slot-content override) — see the README.
     *
     * @return a JSON array string (e.g. {@code [{"document:category":"Legal|Financial|..."}]}),
     *         or {@code null} when not applicable.
     * @since 2025.18
     */
    protected String getSimilarMetadataJsonArrayStr() {
        return null;
    }

    /**
     * Loads all entry IDs from a Nuxeo SQL directory. Used by classification ops to fall back to
     * the {@code cicTextClassification} / {@code cicImageClassification} vocabularies when no
     * explicit {@code classes} list was provided. All entries (including those marked obsolete)
     * are returned.
     *
     * @param directoryName the directory name (e.g. {@code "cicTextClassification"})
     * @return the list of {@code id} values, or an empty list when the directory is empty
     */
    protected List<String> loadDirectoryIds(String directoryName) {
        DirectoryService ds = Framework.getService(DirectoryService.class);
        List<String> out = new ArrayList<>();
        try (Session ds2 = ds.open(directoryName)) {
            for (DocumentModel entry : ds2.query(java.util.Map.of(), java.util.Set.of())) {
                String id = (String) entry.getPropertyValue(ds2.getIdField());
                if (StringUtils.isNotBlank(id)) {
                    out.add(id);
                }
            }
        }
        return out;
    }

    /**
     * Runs the operation. Caller controls saving via {@code saveDocument}.
     *
     * @param session              core session (for save)
     * @param doc                  the input document
     * @param configName           KE contribution name; falls back to {@code "default"} when blank
     * @param instructionsV2JsonStr optional v2 instructions JSON object string for this action
     * @param saveDocument         when {@code true}, save the document after writing
     * @return the (modified) document
     */
    public DocumentModel runForDocument(CoreSession session, DocumentModel doc, String configName,
            String instructionsV2JsonStr, boolean saveDocument) {
        return runForDocument(session, doc, configName, instructionsV2JsonStr, saveDocument,
                NOOP_BATCH_OUTCOME_CONSUMER);
    }

    /**
     * Variant of {@link #runForDocument(CoreSession, DocumentModel, String, String, boolean)} that
     * notifies {@code onBatchComplete} exactly once with the outcome of the call (success, failure,
     * or no-call). Used by {@link CICEnrichmentWork} to fire the
     * {@link CICEnrichmentEvents#CIC_CALL_KE_DONE} event.
     * <p>
     * An unexpected exception (unknown {@code configName}, incomplete credentials, a document that cannot be
     * saved, ...) is reported like in the multi-document path: a {@code CICError} is recorded on the document when
     * possible, the consumer receives a {@code FAILURE} outcome, and the exception is rethrown.
     *
     * @since 2025.20
     */
    public DocumentModel runForDocument(CoreSession session, DocumentModel doc, String configName,
            String instructionsV2JsonStr, boolean saveDocument, Consumer<BatchOutcome> onBatchComplete) {

        if (doc == null) {
            throw new NuxeoException("Input document is required");
        }
        Consumer<BatchOutcome> consumer = onBatchComplete == null ? NOOP_BATCH_OUTCOME_CONSUMER : onBatchComplete;

        // Tells whether the outcome was already reported, so that a failure is reported exactly once.
        AtomicBoolean reported = new AtomicBoolean();
        try {
            return enrichSingleDoc(session, doc, configName, instructionsV2JsonStr, saveDocument, outcome -> {
                reported.set(true);
                consumer.accept(outcome);
            });
        } catch (RuntimeException e) {
            if (!reported.get()) {
                reportUnexpectedSingleDocFailure(session, doc, saveDocument, consumer, e);
            }
            throw e;
        }
    }

    /**
     * Reports an exception that escaped {@link #enrichSingleDoc}, mirroring the catch block of
     * {@link #processBatch}. Without it, the document got no {@code CICError} and no {@code cicCallKEDone} event
     * was fired: in an asynchronous Work, the failure was only visible in the server logs.
     */
    private void reportUnexpectedSingleDocFailure(CoreSession session, DocumentModel doc, boolean saveDocument,
            Consumer<BatchOutcome> consumer, RuntimeException e) {

        LOG.error("Unexpected failure while running KE action {} on document {}", getActionName(), doc.getId(), e);
        try {
            Framework.getService(HylandKEService.class)
                     .setCICError(doc, HylandKEService.SERVICE_LABEL, 0, "Unexpected failure", e.getMessage(), null);
            if (saveDocument) {
                session.saveDocument(doc);
            }
        } catch (RuntimeException recordingFailure) {
            // Typically, the failure was the save itself (e.g. refused by the ACLs): it fails again here.
            e.addSuppressed(recordingFailure);
        }
        try {
            consumer.accept(new BatchOutcome(List.of(doc.getId()),
                    noCallEnvelopeJson("Unexpected failure: " + e.getMessage()), 0, "FAILURE", 0, 1));
        } catch (RuntimeException ex) {
            LOG.warn("Batch-outcome consumer failed for action {}: {}", getActionName(), ex.getMessage(), ex);
        }
    }

    /** Body of {@link #runForDocument}: every expected outcome is reported through {@link #finishSingleDoc}. */
    private DocumentModel enrichSingleDoc(CoreSession session, DocumentModel doc, String configName,
            String instructionsV2JsonStr, boolean saveDocument, Consumer<BatchOutcome> consumer) {

        HylandKEService ke = Framework.getService(HylandKEService.class);
        CICEnrichmentHelper helper = Framework.getService(CICEnrichmentHelper.class);

        // Outcome accumulators (populated below; flushed at the single return point).
        String outcomeStatus;
        int outcomeCode;
        String outcomeEnvelopeJson;

        Blob blob = getBlob(doc);
        if (blob == null) {
            ke.setCICError(doc, HylandKEService.SERVICE_LABEL, 0, "No blob",
                    "No blob available for action " + getActionName() + " on " + doc.getId(), null);
            outcomeStatus = "NO_CALL";
            outcomeCode = 0;
            outcomeEnvelopeJson = noCallEnvelopeJson("No blob");
            return finishSingleDoc(session, doc, saveDocument, consumer, outcomeEnvelopeJson, outcomeCode,
                    outcomeStatus);
        }

        String extra = ServicesUtils.addInstructionsToExtraPayload(instructionsV2JsonStr, null);

        ServiceCallResult result;
        try {
            ServicesUtils.logCICCall(getClass(), CICServiceConstants.SERVICE_CODE_KE, getActionName(),
                    ServicesUtils.targetDocument(doc.getId()));
            result = ke.enrich(StringUtils.isBlank(configName) ? null : configName, blob,
                    List.of(getActionName()), getClasses(), getSimilarMetadataJsonArrayStr(), extra);
        } catch (IOException e) {
            ke.setCICError(doc, HylandKEService.SERVICE_LABEL, 0, "IO error calling KE",
                    e.getMessage(), null);
            outcomeStatus = "FAILURE";
            outcomeCode = 0;
            outcomeEnvelopeJson = noCallEnvelopeJson("IO error calling KE: " + e.getMessage());
            return finishSingleDoc(session, doc, saveDocument, consumer, outcomeEnvelopeJson, outcomeCode,
                    outcomeStatus);
        }

        outcomeEnvelopeJson = result.toJsonString();
        outcomeCode = result.getResponseCode();

        // Top-level response code
        if (result.getResponseCode() != 200) {
            ke.setCICError(doc, HylandKEService.SERVICE_LABEL, result.getResponseCode(),
                    "KE call failed", result.getResponseMessage(), outcomeEnvelopeJson);
            outcomeStatus = "FAILURE";
            return finishSingleDoc(session, doc, saveDocument, consumer, outcomeEnvelopeJson, outcomeCode,
                    outcomeStatus);
        }

        // Inspect inner envelope
        JSONObject envelope = helper.parseEnrichmentResponse(outcomeEnvelopeJson);
        if (envelope == null) {
            ke.setCICError(doc, HylandKEService.SERVICE_LABEL, 200, "Invalid envelope",
                    "Could not parse KE envelope", outcomeEnvelopeJson);
            outcomeStatus = "FAILURE";
            return finishSingleDoc(session, doc, saveDocument, consumer, outcomeEnvelopeJson, outcomeCode,
                    outcomeStatus);
        }

        JSONObject response = envelope.optJSONObject("response");
        String status = response == null ? null : response.optString("status", null);
        if (response == null || !"SUCCESS".equals(status)) {
            ke.setCICError(doc, HylandKEService.SERVICE_LABEL, 200,
                    "KE response not SUCCESS",
                    "status=" + status, outcomeEnvelopeJson);
            outcomeStatus = "FAILURE";
            return finishSingleDoc(session, doc, saveDocument, consumer, outcomeEnvelopeJson, outcomeCode,
                    outcomeStatus);
        }

        // results[0].<resultKey>
        var results = response.optJSONArray("results");
        JSONObject resultEntry = results == null || results.isEmpty() ? null : results.optJSONObject(0);
        JSONObject actionWrapper = resultEntry == null ? null : resultEntry.optJSONObject(getResultKey());
        if (actionWrapper == null) {
            ke.setCICError(doc, HylandKEService.SERVICE_LABEL, 200,
                    "Missing action result", "Result key not found: " + getResultKey(), outcomeEnvelopeJson);
            outcomeStatus = "FAILURE";
            return finishSingleDoc(session, doc, saveDocument, consumer, outcomeEnvelopeJson, outcomeCode,
                    outcomeStatus);
        }
        // Action-level error?
        Object actionError = actionWrapper.opt("error");
        if (actionError != null && actionError != JSONObject.NULL && !String.valueOf(actionError).isEmpty()) {
            ke.setCICError(doc, HylandKEService.SERVICE_LABEL, 200, "Action error",
                    String.valueOf(actionError), outcomeEnvelopeJson);
            outcomeStatus = "FAILURE";
            return finishSingleDoc(session, doc, saveDocument, consumer, outcomeEnvelopeJson, outcomeCode,
                    outcomeStatus);
        }

        Object actionResult = actionWrapper.opt("result");
        if (actionResult == null || actionResult == JSONObject.NULL) {
            ke.setCICError(doc, HylandKEService.SERVICE_LABEL, 200, "Empty action result",
                    "Action returned no result", outcomeEnvelopeJson);
            outcomeStatus = "FAILURE";
            return finishSingleDoc(session, doc, saveDocument, consumer, outcomeEnvelopeJson, outcomeCode,
                    outcomeStatus);
        }

        // applyResult is the only branch that can flip the status from SUCCESS to FAILURE late.
        try {
            applyResult(doc, actionResult);
            ke.clearCICError(doc);
            outcomeStatus = "SUCCESS";
        } catch (RuntimeException ex) {
            LOG.warn("applyResult failed for action {}: {}", getActionName(), ex.getMessage(), ex);
            ke.setCICError(doc, HylandKEService.SERVICE_LABEL, 200, "Failed writing result",
                    ex.getMessage(), outcomeEnvelopeJson);
            outcomeStatus = "FAILURE";
        }

        return finishSingleDoc(session, doc, saveDocument, consumer, outcomeEnvelopeJson, outcomeCode, outcomeStatus);
    }

    /**
     * Saves the document if requested, fires the single-doc {@link BatchOutcome} consumer, and
     * returns the (possibly reassigned) document. Single return point for
     * {@link #runForDocument(CoreSession, DocumentModel, String, String, boolean, Consumer)}.
     */
    private DocumentModel finishSingleDoc(CoreSession session, DocumentModel doc, boolean saveDocument,
            Consumer<BatchOutcome> consumer, String envelopeJson, int code, String status) {
        if (saveDocument) {
            doc = session.saveDocument(doc);
        }
        try {
            consumer.accept(new BatchOutcome(List.of(doc.getId()), envelopeJson, code, status, 0, 1));
        } catch (RuntimeException ex) {
            LOG.warn("Batch-outcome consumer failed for action {}: {}", getActionName(), ex.getMessage(), ex);
        }
        return doc;
    }

    /**
     * Builds a synthetic {@link CICEnrichmentEvents#CTX_RESPONSE_ENVELOPE_JSON} value for paths
     * where no real CIC call was made (e.g. document with no blob, IO error before sending).
     * Mirrors the canonical {@code {responseCode, responseMessage, response}} envelope shape.
     */
    private static String noCallEnvelopeJson(String message) {
        return new JSONObject().put("responseCode", 0)
                               .put("responseMessage", message == null ? "" : message)
                               .put("response", JSONObject.NULL)
                               .toString();
    }

    /**
     * Multi-document variant of {@link #runForDocument}. Processes {@code docs} in sequential
     * batches and returns the same {@link DocumentModelList} reference with each document mutated
     * in place (success path: {@code applyResult} + {@code clearCICError}; failure path:
     * {@code setCICError}).
     * <p>
     * Best-effort semantics:
     * <ul>
     * <li>Docs without a blob get a {@code CICError("No blob")} and are skipped from the CIC
     * payload.</li>
     * <li>If the batch-level call to KE fails (IOException, non-2xx, status != SUCCESS, missing
     * envelope) every doc in that batch gets a {@code CICError}.</li>
     * <li>Per-result errors or missing result keys produce a {@code CICError} on the matching
     * doc.</li>
     * <li>Result entries whose {@code sourceId} is unknown in the current batch are logged as
     * WARN.</li>
     * <li>Docs from the batch absent from the response get a {@code CICError("Missing in CIC
     * response")}.</li>
     * </ul>
     * When {@code saveDocument} is {@code true}, each modified doc is reassigned via
     * {@code doc = session.saveDocument(doc);}. Between batches (only when more batches remain),
     * {@code session.save()} + a transaction commit/restart cycle are issued to keep the
     * transaction bounded.
     * <p>
     * When {@code saveDocument} is {@code false}, the caller owns persistence (including any
     * {@code CICError} markers written in memory; errors are also logged so no information is
     * silently lost).
     *
     * @param session              core session
     * @param docs                 input list; returned mutated in place (same reference)
     * @param configName           KE contribution name; falls back to {@code "default"} when blank
     * @param instructionsV2JsonStr optional v2 instructions JSON object string for this action
     * @param saveDocument         when {@code true}, save each document after writing
     * @param batchSize            batch size; {@code <= 0} uses {@link HylandKEService#getDefaultBatchSize()}
     * @return the same {@code docs} reference, mutated in place
     * @since 2025.16
     */
    public DocumentModelList runForDocuments(CoreSession session, DocumentModelList docs, String configName,
            String instructionsV2JsonStr, boolean saveDocument, int batchSize) {
        return runForDocuments(session, docs, configName, instructionsV2JsonStr, saveDocument, batchSize,
                NOOP_BATCH_OUTCOME_CONSUMER);
    }

    /**
     * Variant of
     * {@link #runForDocuments(CoreSession, DocumentModelList, String, String, boolean, int)} that
     * notifies {@code onBatchComplete} once per batch with the outcome of that batch's KE call
     * (success, failure, or no-call). Used by {@link CICEnrichmentWork} to fire one
     * {@link CICEnrichmentEvents#CIC_CALL_KE_DONE} event per batch.
     *
     * @since 2025.20
     */
    public DocumentModelList runForDocuments(CoreSession session, DocumentModelList docs, String configName,
            String instructionsV2JsonStr, boolean saveDocument, int batchSize,
            Consumer<BatchOutcome> onBatchComplete) {

        if (docs == null) {
            throw new NuxeoException("Input document list is required");
        }
        if (docs.isEmpty()) {
            return docs;
        }
        Consumer<BatchOutcome> consumer = onBatchComplete == null ? NOOP_BATCH_OUTCOME_CONSUMER : onBatchComplete;

        HylandKEService ke = Framework.getService(HylandKEService.class);
        CICEnrichmentHelper helper = Framework.getService(CICEnrichmentHelper.class);

        int defaultBatch = ke.getDefaultBatchSize();
        int effectiveBatch;
        if (batchSize <= 0) {
            effectiveBatch = defaultBatch;
        } else {
            effectiveBatch = batchSize;
            if (batchSize > defaultBatch) {
                LOG.warn("Requested batchSize ({}) is greater than the configured default ({}). Honoring the request.",
                        batchSize, defaultBatch);
            }
        }

        String extra = ServicesUtils.addInstructionsToExtraPayload(instructionsV2JsonStr, null);
        String effectiveConfig = StringUtils.isBlank(configName) ? null : configName;

        int total = docs.size();
        int batchCount = (int) Math.ceil((double) total / (double) effectiveBatch);
        int fromIndex = 0;
        int batchIndex = 0;
        while (fromIndex < total) {
            int toIndex = Math.min(fromIndex + effectiveBatch, total);
            List<DocumentModel> batch = docs.subList(fromIndex, toIndex);

            processBatch(session, batch, effectiveConfig, extra, saveDocument, ke, helper, batchIndex, batchCount,
                    consumer);

            boolean moreBatches = toIndex < total;
            if (moreBatches) {
                // Mandatory inter-batch commit (keeps the transaction bounded).
                session.save();
                TransactionHelper.commitOrRollbackTransaction();
                TransactionHelper.startTransaction();
            }
            fromIndex = toIndex;
            batchIndex++;
        }

        return docs;
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    protected void processBatch(CoreSession session, List<DocumentModel> batch, String configName, String extra,
            boolean saveDocument, HylandKEService ke, CICEnrichmentHelper helper, int batchIndex, int batchCount,
            Consumer<BatchOutcome> consumer) {

        // Capture every doc UID covered by this batch (including those skipped for missing blobs)
        // so the BatchOutcome event reflects the full batch composition, not only the docs that
        // made it into the CIC payload.
        List<String> batchDocIds = new ArrayList<>(batch.size());
        for (DocumentModel d : batch) {
            if (d != null) {
                batchDocIds.add(d.getId());
            }
        }

        // Outcome accumulators (set by the early-exit branches below; flushed at the single
        // end-of-method call to the consumer).
        String outcomeStatus = "SUCCESS";
        int outcomeCode = 200;
        String outcomeEnvelopeJson = null;

        try {
            // Build payload list (only docs with a blob); keep sourceId -> DocumentModel mapping.
            // Use LinkedHashMap to preserve insertion order (helps logs and debugging).
            Map<String, DocumentModel> bySourceId = new LinkedHashMap<>();
            // sourceId -> position in batch, so a saved document can replace the pre-save instance. batch is a
            // subList view of the caller's list, so writing through it updates what the caller gets back.
            Map<String, Integer> indexBySourceId = new HashMap<>();
            List<ContentToProcess> contentObjects = new ArrayList<>();
            for (int i = 0; i < batch.size(); i++) {
                DocumentModel doc = batch.get(i);
                if (doc == null) {
                    continue;
                }
                Blob blob = getBlob(doc);
                if (blob == null) {
                    // getBlob may already have recorded a CICError (e.g. image ops record "Picture view
                    // not found" via the service). If not, fall back to a generic "No blob".
                    if (!doc.hasFacet(CIC_ERROR_FACET)) {
                        ke.setCICError(doc, HylandKEService.SERVICE_LABEL, 0, "No blob",
                                "No blob available for action " + getActionName() + " on " + doc.getId(), null);
                    }
                    if (saveDocument) {
                        batch.set(i, session.saveDocument(doc));
                    }
                    continue;
                }
                String sourceId = doc.getId();
                bySourceId.put(sourceId, doc);
                indexBySourceId.put(sourceId, i);
                contentObjects.add(new ContentToProcess(sourceId, blob));
            }

            if (contentObjects.isEmpty()) {
                // No CIC call made: every doc in the batch was either null or missing a blob.
                outcomeStatus = "NO_CALL";
                outcomeCode = 0;
                outcomeEnvelopeJson = noCallEnvelopeJson("No usable blob in batch");
                return;
            }

            ServiceCallResult result;
            try {
                // Log the actual number of documents sent to CIC, not batch.size(): docs without a usable blob
                // were filtered out above and are never sent.
                ServicesUtils.logCICCall(getClass(), CICServiceConstants.SERVICE_CODE_KE, getActionName(),
                        ServicesUtils.targetDocuments(contentObjects.size()));
                result = ke.enrich(configName, contentObjects, List.of(getActionName()), getClasses(),
                        getSimilarMetadataJsonArrayStr(), extra);
            } catch (IOException e) {
                String msg = "IO error calling KE: " + e.getMessage();
                LOG.warn("KE batch failed (IO): {}", e.getMessage(), e);
                failBatch(session, batch, indexBySourceId, bySourceId, ke, 0, "IO error calling KE", msg,
                        null, saveDocument);
                outcomeStatus = "FAILURE";
                outcomeCode = 0;
                outcomeEnvelopeJson = noCallEnvelopeJson(msg);
                return;
            }

            outcomeEnvelopeJson = result.toJsonString();
            outcomeCode = result.getResponseCode();

            if (result.getResponseCode() != 200) {
                LOG.warn("KE batch failed (HTTP {}): {}", result.getResponseCode(), result.getResponseMessage());
                failBatch(session, batch, indexBySourceId, bySourceId, ke, result.getResponseCode(), "KE call failed",
                        result.getResponseMessage(), outcomeEnvelopeJson, saveDocument);
                outcomeStatus = "FAILURE";
                return;
            }

            JSONObject envelope = helper.parseEnrichmentResponse(outcomeEnvelopeJson);
            if (envelope == null) {
                LOG.warn("KE batch failed: could not parse envelope");
                failBatch(session, batch, indexBySourceId, bySourceId, ke, 200, "Invalid envelope",
                        "Could not parse KE envelope", outcomeEnvelopeJson, saveDocument);
                outcomeStatus = "FAILURE";
                return;
            }
            JSONObject response = envelope.optJSONObject("response");
            String status = response == null ? null : response.optString("status", null);
            if (response == null || !"SUCCESS".equals(status)) {
                LOG.warn("KE batch returned status={} (not SUCCESS)", status);
                failBatch(session, batch, indexBySourceId, bySourceId, ke, 200, "KE response not SUCCESS",
                        "status=" + status, outcomeEnvelopeJson, saveDocument);
                outcomeStatus = "FAILURE";
                return;
            }

            JSONArray results = response.optJSONArray("results");
            JSONArray mapping = result.getObjectKeysMapping();
            // objectKey -> sourceId
            Map<String, String> objectKeyToSourceId = new HashMap<>();
            if (mapping != null) {
                for (int i = 0; i < mapping.length(); i++) {
                    JSONObject entry = mapping.optJSONObject(i);
                    if (entry == null) {
                        continue;
                    }
                    String objectKey = entry.optString("objectKey", null);
                    String sourceId = entry.optString("sourceId", null);
                    if (objectKey != null && sourceId != null) {
                        objectKeyToSourceId.put(objectKey, sourceId);
                    }
                }
            }

            // Track which sourceIds got a result so we can mark missing ones at the end.
            java.util.Set<String> seenSourceIds = new java.util.HashSet<>();

            if (results != null) {
                for (int i = 0; i < results.length(); i++) {
                    JSONObject resultEntry = results.optJSONObject(i);
                    if (resultEntry == null) {
                        continue;
                    }
                    String objectKey = resultEntry.optString("objectKey", null);
                    String sourceId = objectKey == null ? null : objectKeyToSourceId.get(objectKey);
                    if (sourceId == null) {
                        LOG.warn("Orphan KE result entry (no matching sourceId for objectKey={})", objectKey);
                        continue;
                    }
                    DocumentModel doc = bySourceId.get(sourceId);
                    if (doc == null) {
                        LOG.warn("Orphan KE result entry (sourceId={} not in current batch)", sourceId);
                        continue;
                    }
                    seenSourceIds.add(sourceId);

                    JSONObject actionWrapper = resultEntry.optJSONObject(getResultKey());
                    if (actionWrapper == null) {
                        ke.setCICError(doc, HylandKEService.SERVICE_LABEL, 200, "Missing action result",
                                "Result key not found: " + getResultKey(), outcomeEnvelopeJson);
                        persistBatchDoc(session, batch, indexBySourceId, sourceId, doc, saveDocument);
                        continue;
                    }
                    Object actionError = actionWrapper.opt("error");
                    if (actionError != null && actionError != JSONObject.NULL
                            && !String.valueOf(actionError).isEmpty()) {
                        ke.setCICError(doc, HylandKEService.SERVICE_LABEL, 200, "Action error",
                                String.valueOf(actionError), outcomeEnvelopeJson);
                        persistBatchDoc(session, batch, indexBySourceId, sourceId, doc, saveDocument);
                        continue;
                    }
                    Object actionResult = actionWrapper.opt("result");
                    if (actionResult == null || actionResult == JSONObject.NULL) {
                        ke.setCICError(doc, HylandKEService.SERVICE_LABEL, 200, "Empty action result",
                                "Action returned no result", outcomeEnvelopeJson);
                        persistBatchDoc(session, batch, indexBySourceId, sourceId, doc, saveDocument);
                        continue;
                    }
                    try {
                        applyResult(doc, actionResult);
                        ke.clearCICError(doc);
                    } catch (RuntimeException ex) {
                        LOG.warn("applyResult failed for action {} on doc {}: {}", getActionName(), doc.getId(),
                                ex.getMessage(), ex);
                        ke.setCICError(doc, HylandKEService.SERVICE_LABEL, 200, "Failed writing result",
                                ex.getMessage(), outcomeEnvelopeJson);
                    }
                    persistBatchDoc(session, batch, indexBySourceId, sourceId, doc, saveDocument);
                }
            }

            // Mark missing docs (sent in payload but absent from results)
            for (Map.Entry<String, DocumentModel> e : bySourceId.entrySet()) {
                if (!seenSourceIds.contains(e.getKey())) {
                    DocumentModel doc = e.getValue();
                    LOG.warn("Doc {} is missing from KE response", doc.getId());
                    ke.setCICError(doc, HylandKEService.SERVICE_LABEL, 200, "Missing in CIC response",
                            "Doc " + doc.getId() + " absent from response.results", outcomeEnvelopeJson);
                    persistBatchDoc(session, batch, indexBySourceId, e.getKey(), doc, saveDocument);
                }
            }
            // outcomeStatus stays "SUCCESS" (envelope-level success; per-doc errors are tracked
            // via CICError, not by switching the batch-level event status).
        } catch (RuntimeException e) {
            /*
             * Any unexpected failure must be reported as such. The accumulators are initialised to SUCCESS/200,
             * so without this branch an exception escaping the try block made the finally fire a cicCallKEDone
             * event claiming success for a batch that was never even sent. A listener acting on that status would
             * act on a lie. The exception is still rethrown: it is a bug, not a per-document error.
             */
            LOG.error("Unexpected failure while processing a KE batch for action {}", getActionName(), e);
            outcomeStatus = "FAILURE";
            outcomeCode = 0;
            outcomeEnvelopeJson = noCallEnvelopeJson("Unexpected failure: " + e.getMessage());
            throw e;
        } finally {
            try {
                String envelopeJson = outcomeEnvelopeJson != null ? outcomeEnvelopeJson
                        : noCallEnvelopeJson("No KE call made");
                consumer.accept(new BatchOutcome(batchDocIds, envelopeJson, outcomeCode, outcomeStatus, batchIndex,
                        batchCount));
            } catch (RuntimeException ex) {
                LOG.warn("Batch-outcome consumer failed for action {}: {}", getActionName(), ex.getMessage(), ex);
            }
        }
    }

    /** Mark every payload-eligible doc in the batch with a CICError (used for batch-level failures). */
    protected void failBatch(CoreSession session, List<DocumentModel> batch, Map<String, Integer> indexBySourceId,
            Map<String, DocumentModel> bySourceId, HylandKEService ke, int responseCode, String shortMessage,
            String fullMessage, String fullJson, boolean saveDocument) {
        for (Map.Entry<String, DocumentModel> entry : bySourceId.entrySet()) {
            DocumentModel doc = entry.getValue();
            ke.setCICError(doc, HylandKEService.SERVICE_LABEL, responseCode, shortMessage, fullMessage, fullJson);
            persistBatchDoc(session, batch, indexBySourceId, entry.getKey(), doc, saveDocument);
        }
    }

    /**
     * Saves the document if requested, and writes the saved instance back into {@code batch}.
     * <p>
     * {@code batch} is a {@code subList} view of the caller's list, so the replacement propagates to the list the
     * caller gets back. Without it the caller kept pre-save instances, whose change token and system metadata are
     * already stale.
     *
     * @since 2025.22
     */
    protected void persistBatchDoc(CoreSession session, List<DocumentModel> batch,
            Map<String, Integer> indexBySourceId, String sourceId, DocumentModel doc, boolean saveDocument) {

        if (!saveDocument) {
            return;
        }
        DocumentModel saved = session.saveDocument(doc);
        Integer index = indexBySourceId.get(sourceId);
        if (index != null) {
            batch.set(index, saved);
        }
    }

    /**
     * Saves the document if requested, and returns the instance the caller should keep.
     * <p>
     * {@code session.saveDocument} returns a new instance; ignoring it left the caller's list holding pre-save
     * documents, whose change token and system metadata are already stale.
     */
    protected DocumentModel persistIfNeeded(CoreSession session, DocumentModel doc, boolean saveDocument) {
        if (saveDocument) {
            return session.saveDocument(doc);
        }
        return doc;
    }

    /** Local copy of the {@code CICError} facet name to avoid coupling to the impl class. */
    protected static final String CIC_ERROR_FACET = "CICError";

    /* ==================== Async dispatch (runAsynchronously=true) ==================== */

    /**
     * Schedules a {@link CICEnrichmentWork} for a single document and returns immediately. The
     * concrete op subclass is rebuilt inside the Work via reflection and its {@code @Param} fields
     * are restored from {@code paramsJson} through {@link #applyAsyncParams(JSONObject)}.
     * <p>
     * Persistence is always forced to {@code saveDocument=true} inside the Work — the caller's
     * value is ignored because asynchronous callers have no way to see the resulting documents.
     * The caller's choice is logged once (WARN) when it was {@code false}.
     *
     * @param session  core session (used only to read the repository name)
     * @param doc      the input document
     * @param paramsJson JSON object string holding the original {@code @Param} values
     * @since 2025.16
     */
    public void scheduleAsyncForDocument(CoreSession session, DocumentModel doc, JSONObject paramsJson) {
        if (doc == null) {
            throw new NuxeoException("Input document is required");
        }
        warnIfSaveDocumentFalse(paramsJson);
        WorkManager wm = Framework.getService(WorkManager.class);
        CICEnrichmentWork work = new CICEnrichmentWork(session.getRepositoryName(), List.of(doc.getId()),
                getClass().getName(), paramsJson.toString(), false);
        work.setOriginatingUsername(originatingUsername(session));
        wm.schedule(work, true);
        ServicesUtils.logIfMoreLogs(getClass(),
                "Scheduled CICEnrichmentWork (single doc " + doc.getId() + ") for op " + getClass().getName());
    }

    /**
     * Schedules a {@link CICEnrichmentWork} for a list of documents and returns immediately. The
     * Work runs the standard batched {@link #runForDocuments} code path (so batching, inter-batch
     * commits and per-doc {@code CICError} marking are unchanged).
     *
     * @param session  core session (used only to read the repository name)
     * @param docs     the input list
     * @param paramsJson JSON object string holding the original {@code @Param} values
     * @since 2025.16
     */
    public void scheduleAsyncForDocuments(CoreSession session, DocumentModelList docs, JSONObject paramsJson) {
        if (docs == null || docs.isEmpty()) {
            return;
        }
        warnIfSaveDocumentFalse(paramsJson);
        List<String> ids = new ArrayList<>(docs.size());
        for (DocumentModel d : docs) {
            if (d != null) {
                ids.add(d.getId());
            }
        }
        WorkManager wm = Framework.getService(WorkManager.class);
        CICEnrichmentWork work = new CICEnrichmentWork(session.getRepositoryName(), ids, getClass().getName(),
                paramsJson.toString(), true);
        work.setOriginatingUsername(originatingUsername(session));
        wm.schedule(work, true);
        ServicesUtils.logIfMoreLogs(getClass(),
                "Scheduled CICEnrichmentWork (" + ids.size() + " docs) for op " + getClass().getName());
    }

    /**
     * Returns the name of the user the asynchronous Work must run as, or {@code null} when the call already
     * happens in a system context.
     * <p>
     * This is what allows {@link CICEnrichmentWork} to open a <b>user</b> session instead of a system one. Running
     * the Work as {@code system} would let anyone holding only READ on a document trigger a write on it simply by
     * passing {@code runAsynchronously=true}, whereas the synchronous code path correctly enforces the ACLs. It
     * also kept {@code dc:lastContributor} and the {@code cicCallKEDone} event principal set to {@code system}
     * instead of the real user.
     *
     * @param session the session the operation runs in
     * @return the user name, or {@code null} for a system context
     * @since 2025.22
     */
    protected static String originatingUsername(CoreSession session) {

        NuxeoPrincipal principal = session == null ? null : session.getPrincipal();
        if (principal == null || LoginComponent.isSystemLogin(principal)) {
            return null;
        }
        String name = principal.getName();
        if (StringUtils.isBlank(name) || LoginComponent.SYSTEM_USERNAME.equals(name)) {
            return null;
        }
        return name;
    }

    /**
     * Logs a one-shot WARN when {@code saveDocument=false} was passed together with
     * {@code runAsynchronously=true}. Async callers cannot inspect the returned document(s), so
     * the Work always saves regardless of this flag.
     * <p>
     * {@link #baseParamsJson} only writes {@code saveDocument} when the caller explicitly passed it: a caller who
     * simply omitted the parameter must not be warned about a value they never chose.
     */
    protected void warnIfSaveDocumentFalse(JSONObject paramsJson) {
        if (paramsJson.has("saveDocument") && !paramsJson.optBoolean("saveDocument", false)) {
            LOG.warn(
                    "{} called with runAsynchronously=true and saveDocument=false. saveDocument is forced to true"
                            + " inside the background Work (async callers cannot read the result).",
                    getClass().getSimpleName());
        }
    }

    /**
     * Reapplies the {@code @Param} values captured at scheduling time onto a freshly instantiated
     * op (used by {@link CICEnrichmentWork} when running in the background). The default
     * implementation handles the params declared on this base class. Subclasses with additional
     * {@code @Param} fields (e.g. {@code renditionName}, {@code xpath}, {@code classes}) MUST
     * override this method, call {@code super.applyAsyncParams(params)}, then set their own
     * fields from {@code params}.
     * <p>
     * Reflection is intentionally NOT used here: each subclass owns its parameter contract.
     *
     * @param params the JSON object built by the original op call
     * @since 2025.16
     */
    public void applyAsyncParams(JSONObject params) {
        // Base class: no fields to restore. Subclasses override and set their @Param fields.
    }

    /**
     * Convenience helper for subclasses: builds the params JSON skeleton with the params shared by
     * every {@code CIC.*} document op ({@code configName}, {@code instructionsV2JsonStr},
     * {@code saveDocument}, {@code batchSize}). Subclasses append their own fields.
     * <p>
     * {@code saveDocument} is a {@code Boolean} so that {@code null}, a parameter the caller did not pass, can be
     * told apart from an explicit {@code false}: only the latter is written, see {@link #warnIfSaveDocumentFalse}.
     *
     * @since 2025.16
     */
    public static JSONObject baseParamsJson(String configName, String instructionsV2JsonStr, Boolean saveDocument,
            int batchSize) {
        JSONObject json = new JSONObject();
        if (configName != null) {
            json.put("configName", configName);
        }
        if (instructionsV2JsonStr != null) {
            json.put("instructionsV2JsonStr", instructionsV2JsonStr);
        }
        if (saveDocument != null) {
            json.put("saveDocument", saveDocument.booleanValue());
        }
        json.put("batchSize", batchSize);
        return json;
    }

}
