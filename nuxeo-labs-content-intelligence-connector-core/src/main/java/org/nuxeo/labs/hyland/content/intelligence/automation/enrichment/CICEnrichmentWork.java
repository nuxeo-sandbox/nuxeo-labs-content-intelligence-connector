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
 *     Thibaud Arguillere
 */
package org.nuxeo.labs.hyland.content.intelligence.automation.enrichment;

import static org.nuxeo.labs.hyland.content.intelligence.automation.enrichment.CICEnrichmentEvents.CIC_CALL_KE_DONE;
import static org.nuxeo.labs.hyland.content.intelligence.automation.enrichment.CICEnrichmentEvents.CTX_ACTION_NAME;
import static org.nuxeo.labs.hyland.content.intelligence.automation.enrichment.CICEnrichmentEvents.CTX_BATCH_COUNT;
import static org.nuxeo.labs.hyland.content.intelligence.automation.enrichment.CICEnrichmentEvents.CTX_BATCH_INDEX;
import static org.nuxeo.labs.hyland.content.intelligence.automation.enrichment.CICEnrichmentEvents.CTX_CONFIG_NAME;
import static org.nuxeo.labs.hyland.content.intelligence.automation.enrichment.CICEnrichmentEvents.CTX_DOC_IDS;
import static org.nuxeo.labs.hyland.content.intelligence.automation.enrichment.CICEnrichmentEvents.CTX_IS_LIST_INPUT;
import static org.nuxeo.labs.hyland.content.intelligence.automation.enrichment.CICEnrichmentEvents.CTX_OP_CLASS_NAME;
import static org.nuxeo.labs.hyland.content.intelligence.automation.enrichment.CICEnrichmentEvents.CTX_RESPONSE_CODE;
import static org.nuxeo.labs.hyland.content.intelligence.automation.enrichment.CICEnrichmentEvents.CTX_RESPONSE_ENVELOPE_JSON;
import static org.nuxeo.labs.hyland.content.intelligence.automation.enrichment.CICEnrichmentEvents.CTX_RESPONSE_STATUS;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.json.JSONObject;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.core.api.DocumentRef;
import org.nuxeo.ecm.core.api.IdRef;
import org.nuxeo.ecm.core.api.NuxeoException;
import org.nuxeo.ecm.core.api.impl.DocumentModelListImpl;
import org.nuxeo.ecm.core.event.EventProducer;
import org.nuxeo.ecm.core.event.impl.DocumentEventContext;
import org.nuxeo.ecm.core.work.AbstractWork;
import org.nuxeo.labs.hyland.content.intelligence.automation.enrichment.AbstractCICEnrichmentOp.BatchOutcome;
import org.nuxeo.runtime.api.Framework;
import org.nuxeo.runtime.transaction.TransactionHelper;

/**
 * Generic background {@link org.nuxeo.ecm.core.work.api.Work Work} that executes a
 * {@code CIC.*} Knowledge Enrichment operation asynchronously.
 * <p>
 * Scheduled by {@link AbstractCICEnrichmentOp#scheduleAsyncForDocument} /
 * {@link AbstractCICEnrichmentOp#scheduleAsyncForDocuments} when the caller passes
 * {@code runAsynchronously=true} on any of the {@code CIC.*} document operations. The Work:
 * <ul>
 * <li>Re-instantiates the concrete operation class via reflection.</li>
 * <li>Replays the original {@code @Param} values via
 * {@link AbstractCICEnrichmentOp#applyAsyncParams(JSONObject)}.</li>
 * <li>Calls {@link AbstractCICEnrichmentOp#runForDocument} (single) or
 * {@link AbstractCICEnrichmentOp#runForDocuments} (list) with {@code saveDocument=true} —
 * the caller's {@code saveDocument} value is intentionally overridden because the Work owns
 * persistence (the caller has no other way to see the resulting documents).</li>
 * <li>Fires one {@link CICEnrichmentEvents#CIC_CALL_KE_DONE} event per batch (one per actual
 * KE call). Single-doc Work = 1 event; multi-doc Work with N batches = N events. The current
 * transaction is committed just before each firing, so the enriched values are already durable
 * whatever the listener declaration (inline, post-commit, synchronous or asynchronous) — a
 * listener that throws or marks its transaction rollback-only cannot discard them, and it does
 * not fail the Work either (logged at WARN). See {@link CICEnrichmentEvents} for the full
 * event-context contract.</li>
 * </ul>
 * <p>
 * Errors are recorded on each document via the existing {@code CICError} facet by the same
 * code path that runs synchronously. The Work itself only fails when it cannot even load the
 * documents or instantiate the op class.
 * <p>
 * Since 2025.22 the Work runs in a <b>user</b> session, opened for the user who scheduled it (see
 * {@link #openEnrichmentSession()}). It therefore enforces the same permissions as the synchronous code path: a
 * user who may read but not write a document no longer causes it to be modified. A permission failure surfaces as
 * a {@code CICError} facet on the document, like any other per-document error.
 * <p>
 * All instances run under the {@code cicEnrichment} category, routed to the dedicated {@code cicEnrichment} queue
 * ({@code OSGI-INF/cic-workmanager-contrib.xml}, 1 thread by default). Tune it via
 * {@code nuxeo.works.queue.cicEnrichment.maxThreads} in {@code nuxeo.conf}.
 *
 * @since 2025.16
 */
public class CICEnrichmentWork extends AbstractWork {

    private static final long serialVersionUID = 1L;

    private static final Logger LOG = LogManager.getLogger(CICEnrichmentWork.class);

    public static final String CATEGORY = "cicEnrichment";

    /** Fully-qualified class name of the concrete {@code CIC.*} op to run. */
    protected final String opClassName;

    /** Document ids to process (all in the same repository, see {@link #repositoryName}). */
    protected final List<String> docIds;

    /** Serialized params (the same {@code @Param} values that drove the original call). */
    protected final String paramsJson;

    /** True when the original input was a {@code DocumentModelList}. */
    protected final boolean isListInput;

    /**
     * @param repositoryName the doc repository
     * @param docIds         doc ids to process
     * @param opClassName    FQN of the {@link AbstractCICEnrichmentOp} subclass to run
     * @param paramsJson     JSON object string of the original {@code @Param} values
     * @param isListInput    {@code true} when the original input was a list (drives the batched
     *                       multi-doc code path); {@code false} for a single document
     */
    public CICEnrichmentWork(String repositoryName, List<String> docIds, String opClassName,
            String paramsJson, boolean isListInput) {
        this.repositoryName = repositoryName;
        this.docIds = List.copyOf(docIds);
        this.opClassName = opClassName;
        this.paramsJson = paramsJson;
        this.isListInput = isListInput;
        // Pinpoint the Work on the first doc (for the Admin Active Workers UI).
        if (!this.docIds.isEmpty()) {
            this.docId = this.docIds.get(0);
        }
    }

    @Override
    public String getCategory() {
        return CATEGORY;
    }

    @Override
    public String getTitle() {
        String simpleName = opClassName.substring(opClassName.lastIndexOf('.') + 1);
        return "CIC Enrichment: " + simpleName + " (" + docIds.size() + " doc"
                + (docIds.size() == 1 ? "" : "s") + ")";
    }

    @Override
    public int getRetryCount() {
        // Best-effort: a transient CIC failure will leave a CICError on the docs, no retry.
        return 0;
    }

    @Override
    public void work() {
        if (docIds.isEmpty()) {
            return;
        }

        AbstractCICEnrichmentOp op = instantiateOp();
        JSONObject params = new JSONObject(paramsJson == null ? "{}" : paramsJson);
        op.applyAsyncParams(params);

        String configName = params.optString("configName", null);
        String instructionsV2 = params.optString("instructionsV2JsonStr", null);
        int batchSize = params.optInt("batchSize", 0);

        openEnrichmentSession();

        // Per-batch event firer. Builds a DocumentEventContext (principal = first batch doc) and
        // fires cicCallKEDone via the EventProducer. A listener throwing must NOT fail the Work.
        Consumer<BatchOutcome> fireEvent = outcome -> {
            try {
                if (outcome == null || outcome.docIds == null || outcome.docIds.isEmpty()) {
                    return;
                }
                /*
                 * Commit BEFORE firing so the enriched values are durable whatever the listener
                 * declaration (inline, post-commit, synchronous or asynchronous): a listener that
                 * throws or marks its transaction rollback-only can no longer discard the CIC
                 * results. Note that isTransactionActive() is false when the transaction is already
                 * marked rollback-only, hence the explicit second test.
                 */
                if (TransactionHelper.isTransactionMarkedRollback()) {
                    LOG.warn(
                            "Transaction already marked rollback-only before firing {} for op {}: the enrichment"
                                    + " results of this batch are lost.",
                            CIC_CALL_KE_DONE, opClassName);
                    TransactionHelper.commitOrRollbackTransaction();
                    TransactionHelper.startTransaction();
                } else if (TransactionHelper.isTransactionActive()) {
                    session.save();
                    TransactionHelper.commitOrRollbackTransaction();
                    TransactionHelper.startTransaction();
                }

                DocumentRef principalRef = new IdRef(outcome.docIds.get(0));
                if (!session.exists(principalRef)) {
                    LOG.warn("CICEnrichmentWork: principal doc {} no longer exists, event skipped",
                            outcome.docIds.get(0));
                    return;
                }

                DocumentModel principal = session.getDocument(principalRef);
                DocumentEventContext ctx = new DocumentEventContext(session, session.getPrincipal(), principal);
                ctx.setProperty(CTX_ACTION_NAME, op.getActionName());
                ctx.setProperty(CTX_OP_CLASS_NAME, opClassName);
                if (configName != null) {
                    ctx.setProperty(CTX_CONFIG_NAME, configName);
                }
                // ArrayList is Serializable; defensive copy to decouple from BatchOutcome's view.
                ctx.setProperty(CTX_DOC_IDS, new ArrayList<>(outcome.docIds));
                ctx.setProperty(CTX_RESPONSE_ENVELOPE_JSON, outcome.responseEnvelopeJson);
                ctx.setProperty(CTX_RESPONSE_CODE, Integer.valueOf(outcome.responseCode));
                ctx.setProperty(CTX_RESPONSE_STATUS, outcome.responseStatus);
                ctx.setProperty(CTX_BATCH_INDEX, Integer.valueOf(outcome.batchIndex));
                ctx.setProperty(CTX_BATCH_COUNT, Integer.valueOf(outcome.batchCount));
                ctx.setProperty(CTX_IS_LIST_INPUT, Boolean.valueOf(isListInput));
                Framework.getService(EventProducer.class).fireEvent(ctx.newEvent(CIC_CALL_KE_DONE));
            } catch (RuntimeException ex) {
                LOG.error("Failed to fire {} event for op {}: {}", CIC_CALL_KE_DONE, opClassName, ex.getMessage(), ex);
            }
        };

        if (isListInput) {
            DocumentModelListImpl docs = new DocumentModelListImpl();
            for (String id : docIds) {
                DocumentRef ref = new IdRef(id);
                if (session.exists(ref)) {
                    docs.add(session.getDocument(ref));
                } else {
                    LOG.warn("CICEnrichmentWork: doc {} no longer exists, skipped", id);
                }
            }
            if (!docs.isEmpty()) {
                op.runForDocuments(session, docs, configName, instructionsV2, true, batchSize, fireEvent);
            }
        } else {
            // Single-doc path.
            String id = docIds.get(0);
            DocumentRef ref = new IdRef(id);
            if (!session.exists(ref)) {
                LOG.warn("CICEnrichmentWork: doc {} no longer exists, skipped", id);
                return;
            }
            DocumentModel doc = session.getDocument(ref);
            op.runForDocument(session, doc, configName, instructionsV2, true, fireEvent);
        }
    }

    /**
     * Opens the session the enrichment runs in.
     * <p>
     * A <b>user</b> session is opened whenever the scheduling code captured an originating user name, so the
     * asynchronous path enforces exactly the same ACLs as the synchronous one. Running as {@code system} used to
     * let a user holding only READ on a document trigger a write on it just by passing
     * {@code runAsynchronously=true}, and attributed the modification to {@code system} in
     * {@code dc:lastContributor} and in the {@code cicCallKEDone} event principal.
     * <p>
     * The system session is kept as a fallback for two cases: an operation legitimately called from a system
     * context (another Work, a system Automation chain), and a Work deserialized from a queue that was persisted
     * by a version of the plugin older than 2025.22, which carries no originating user name.
     *
     * @since 2025.22
     */
    protected void openEnrichmentSession() {
        if (getOriginatingUsername() == null) {
            LOG.debug("No originating user name for op {}, running as system", opClassName);
            openSystemSession();
            return;
        }
        openUserSession();
    }

    /** Reflective instantiation of the {@code CIC.*} op subclass. */
    protected AbstractCICEnrichmentOp instantiateOp() {
        try {
            Class<?> clazz = Class.forName(opClassName);
            if (!AbstractCICEnrichmentOp.class.isAssignableFrom(clazz)) {
                throw new NuxeoException(
                        "Class " + opClassName + " is not an AbstractCICEnrichmentOp subclass");
            }
            return (AbstractCICEnrichmentOp) clazz.getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new NuxeoException("Failed to instantiate CIC op " + opClassName, e);
        }
    }

    /**
     * Returns a defensive copy of the doc id list. Provided for tests / monitoring.
     */
    public List<String> getDocIds() {
        return new ArrayList<>(docIds);
    }

    public String getOpClassName() {
        return opClassName;
    }
}
