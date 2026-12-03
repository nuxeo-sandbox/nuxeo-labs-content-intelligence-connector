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
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.core.LogEvent;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.nuxeo.ecm.automation.AutomationService;
import org.nuxeo.ecm.automation.OperationContext;
import org.nuxeo.ecm.automation.test.AutomationFeature;
import org.nuxeo.ecm.core.api.CoreSession;
import org.nuxeo.labs.hyland.content.intelligence.automation.enrichment.CICGetImageDescriptionOp;
import org.nuxeo.labs.hyland.content.intelligence.http.ServiceCallResult;
import org.nuxeo.labs.hyland.content.intelligence.service.CICServiceConstants;
import org.nuxeo.labs.hyland.content.intelligence.service.enrichment.HylandKEServiceImpl;
import org.nuxeo.runtime.api.Framework;
import org.nuxeo.runtime.test.runner.Deploy;
import org.nuxeo.runtime.test.runner.Features;
import org.nuxeo.runtime.test.runner.FeaturesRunner;
import org.nuxeo.runtime.test.runner.LogCaptureFeature;
import org.nuxeo.runtime.test.runner.TransactionalFeature;

import jakarta.inject.Inject;

/**
 * The per-call traces (KE result polling, async Work scheduling) are logged when, and only when,
 * {@code nuxeo.hyland.cic.moreLogs} is enabled. Runs offline: the KE polling answers are scripted, and the async
 * Work runs on a blob-less document, which never calls CIC.
 *
 * @since 2025.24
 */
@RunWith(FeaturesRunner.class)
@Features({ AutomationFeature.class, LogCaptureFeature.class })
@Deploy("nuxeo-hyland-content-intelligence-connector-core")
@LogCaptureFeature.FilterWith(TestMoreLogsTraces.TraceFilter.class)
public class TestMoreLogsTraces {

    protected static final String JOB_ID = "some-job-id";

    /** Captures the per-call traces, whatever the logger they go through. */
    public static class TraceFilter implements LogCaptureFeature.Filter {

        @Override
        public boolean accept(LogEvent event) {
            String message = event.getMessage().getFormattedMessage();
            return message.contains("pullEnrichmentResults for Job ID")
                    || message.contains("Scheduled CICEnrichmentWork");
        }
    }

    /** Answers the KE result polling at once, without any HTTP call. */
    protected static class ScriptedKEService extends HylandKEServiceImpl {

        @Override
        public ServiceCallResult getJobIdResult(String configName, String jobId) {
            return new ServiceCallResult("{\"results\": []}", 200, "OK");
        }

        protected void pull(String jobId) {
            pullEnrichmentResults(null, jobId);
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

    @After
    public void resetMoreLogs() {
        Framework.getProperties().remove(CICServiceConstants.MORE_LOGS_PARAM);
    }

    protected void produceTraces() throws Exception {
        new ScriptedKEService().pull(JOB_ID);

        OperationContext ctx = new OperationContext(session);
        ctx.setInput(session.createDocument(session.createDocumentModel("/", "trace-doc", "File")));
        automationService.run(ctx, CICGetImageDescriptionOp.ID, Map.of("runAsynchronously", true));
        // Commits, so that the Work is scheduled and runs, and waits for it
        txFeature.nextTransaction();
    }

    /** These lines used to be logged at INFO on every call, moreLogs or not. */
    @Test
    public void tracesShouldBeSilentWithoutMoreLogs() throws Exception {
        produceTraces();

        assertEquals(List.of(), logs.getCaughtEventMessages());
    }

    @Test
    public void tracesShouldBeLoggedWithMoreLogs() throws Exception {
        Framework.getProperties().setProperty(CICServiceConstants.MORE_LOGS_PARAM, "true");
        produceTraces();

        List<String> messages = logs.getCaughtEventMessages();
        assertEquals(messages.toString(), 2, messages.size());
        assertTrue(messages.toString(), messages.get(0).contains("pullEnrichmentResults for Job ID '" + JOB_ID + "'"));
        assertTrue(messages.toString(), messages.get(1).contains("Scheduled CICEnrichmentWork (single doc"));
    }
}
