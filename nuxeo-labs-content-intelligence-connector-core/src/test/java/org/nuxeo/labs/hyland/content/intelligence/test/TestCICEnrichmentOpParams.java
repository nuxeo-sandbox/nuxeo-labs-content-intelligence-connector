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
 *     Thibaud Arguillere
 */
package org.nuxeo.labs.hyland.content.intelligence.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;

import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.LogEvent;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.nuxeo.ecm.automation.AutomationService;
import org.nuxeo.ecm.automation.OperationContext;
import org.nuxeo.ecm.automation.OperationException;
import org.nuxeo.ecm.automation.test.AutomationFeature;
import org.nuxeo.ecm.core.api.CoreSession;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.labs.hyland.content.intelligence.automation.enrichment.CICGetImageDescriptionOp;
import org.nuxeo.labs.hyland.content.intelligence.automation.enrichment.CICGetImageEmbeddingsOp;
import org.nuxeo.labs.hyland.content.intelligence.automation.enrichment.CICGetTextEmbeddingsOp;
import org.nuxeo.runtime.test.runner.Deploy;
import org.nuxeo.runtime.test.runner.Features;
import org.nuxeo.runtime.test.runner.FeaturesRunner;
import org.nuxeo.runtime.test.runner.LogCaptureFeature;
import org.nuxeo.runtime.test.runner.TransactionalFeature;

import jakarta.inject.Inject;

/**
 * Parameter handling of the {@code CIC.*} document operations. Runs offline: the documents are blob-less
 * {@code File}s, so no call to CIC is ever made, and the embeddings checks happen before any call.
 *
 * @since 2025.24
 */
@RunWith(FeaturesRunner.class)
@Features({ AutomationFeature.class, LogCaptureFeature.class })
@Deploy("nuxeo-hyland-content-intelligence-connector-core")
@LogCaptureFeature.FilterWith(TestCICEnrichmentOpParams.SaveDocumentWarnFilter.class)
public class TestCICEnrichmentOpParams {

    /** Captures the WARN logged when an asynchronous call passes saveDocument=false. */
    public static class SaveDocumentWarnFilter implements LogCaptureFeature.Filter {

        @Override
        public boolean accept(LogEvent event) {
            return Level.WARN.equals(event.getLevel())
                    && event.getMessage().getFormattedMessage().contains("saveDocument=false");
        }
    }

    @Inject
    protected CoreSession session;

    @Inject
    protected AutomationService automationService;

    @Inject
    protected TransactionalFeature txFeature;

    @Inject
    protected LogCaptureFeature.Result logs;

    protected DocumentModel createFile(String name) {
        return session.createDocument(session.createDocumentModel("/", name, "File"));
    }

    protected Object run(String opId, DocumentModel doc, Map<String, Object> params) throws OperationException {
        OperationContext ctx = new OperationContext(session);
        ctx.setInput(doc);
        return automationService.run(ctx, opId, params);
    }

    /**
     * The WARN used to fire on every asynchronous call that simply did not pass {@code saveDocument}, since the
     * parameter was a primitive defaulting to {@code false}.
     */
    @Test
    public void asyncCallWithoutSaveDocumentShouldNotWarn() throws Exception {
        DocumentModel doc = createFile("async-no-save-param");
        run(CICGetImageDescriptionOp.ID, doc, Map.of("runAsynchronously", true));
        // Commits, so that the Work is scheduled and runs, and waits for it
        txFeature.nextTransaction();

        assertEquals(List.of(), logs.getCaughtEventMessages());
    }

    @Test
    public void asyncCallWithExplicitSaveDocumentFalseShouldWarn() throws Exception {
        DocumentModel doc = createFile("async-save-false");
        run(CICGetImageDescriptionOp.ID, doc, Map.of("runAsynchronously", true, "saveDocument", false));
        txFeature.nextTransaction();

        assertEquals(1, logs.getCaughtEvents().size());
    }

    /** Synchronous path: an omitted saveDocument still means false, and true still saves. */
    @Test
    public void syncCallShouldOnlySaveWhenAsked() throws Exception {
        DocumentModel notSaved = createFile("sync-no-save-param");
        DocumentModel saved = createFile("sync-save-true");
        txFeature.nextTransaction();

        DocumentModel result = (DocumentModel) run(CICGetImageDescriptionOp.ID, notSaved, Map.of());
        assertTrue("The op should have recorded the error in memory", result.hasFacet("CICError"));
        assertFalse("Without saveDocument, the document must not be saved",
                session.getDocument(notSaved.getRef()).hasFacet("CICError"));

        run(CICGetImageDescriptionOp.ID, saved, Map.of("saveDocument", true));
        assertTrue("With saveDocument=true, the document must be saved",
                session.getDocument(saved.getRef()).hasFacet("CICError"));
    }

    /**
     * An unknown configName used to be reported as "no embeddingsFacet configured" and the document returned
     * unchanged, while every other CIC.* op fails on it.
     */
    @Test
    public void embeddingsOpsShouldFailOnAnUnknownConfigName() {
        DocumentModel doc = createFile("embeddings-unknown-config");
        for (String opId : new String[] { CICGetImageEmbeddingsOp.ID, CICGetTextEmbeddingsOp.ID }) {
            Exception e = assertThrows(opId + " accepted an unknown configName", Exception.class,
                    () -> run(opId, doc, Map.of("configName", "no-such-config")));
            assertTrue(opId + " failed for another reason: " + e,
                    ExceptionUtils.getThrowableList(e)
                                  .stream()
                                  .anyMatch(t -> String.valueOf(t.getMessage())
                                                       .contains("No configuration named 'no-such-config'")));
        }
    }

    /** The plugin's default contribution configures no embeddings: still a skip, not an error. */
    @Test
    public void embeddingsOpsShouldStillSkipWhenEmbeddingsAreNotConfigured() throws Exception {
        DocumentModel doc = createFile("embeddings-not-configured");
        for (String opId : new String[] { CICGetImageEmbeddingsOp.ID, CICGetTextEmbeddingsOp.ID }) {
            DocumentModel result = (DocumentModel) run(opId, doc, Map.of());
            assertFalse(opId + " should have returned the document unchanged", result.hasFacet("CICError"));
        }
    }
}
