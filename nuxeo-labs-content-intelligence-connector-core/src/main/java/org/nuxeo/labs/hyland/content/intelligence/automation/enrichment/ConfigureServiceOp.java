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
import org.nuxeo.labs.hyland.content.intelligence.service.CICServiceConstants;
import org.nuxeo.labs.hyland.content.intelligence.service.enrichment.HylandKEService;

/**
 * Configure runtime tuning of the Knowledge Enrichment service.
 * <p>
 * Since 2025.23 the operation no longer declares the {@code useKEV2} parameter: the plugin only uses Knowledge
 * Enrichment v2. Automation silently ignores an undeclared parameter, so existing callers still passing it keep
 * working.
 *
 * @since 2025.16 (note: not properly tracked, exact first-release version unknown)
 */
@Operation(id = ConfigureServiceOp.ID, category = CICServiceConstants.OPERATION_CATEGORY,
        label = "Configure Calls to Service", description = ""
        + "Allows for dynamically changing some settings when calling the service."
        + " maxTries and sleepIntervalMS: if a value is 0 => reset to configuration or default value."
        + " If -1 (or not passed) => do not change.")
public class ConfigureServiceOp {

    public static final String ID = "HylandKnowledgeEnrichment.Configure";

    @Context
    protected HylandKEService keService;

    @Param(name = "maxTries", required = false)
    protected Integer maxTries = null;

    @Param(name = "sleepIntervalMS", required = false)
    protected Integer sleepIntervalMS = null;

    @OperationMethod
    public void run() {

        /*
         * Both settings use the same convention: 0 => reset to the configuration/default value, -1 => leave
         * unchanged, anything else => apply. A missing parameter must therefore map to -1, NOT to a real value:
         * passing 1 here used to set pullResultsMaxTries=1 on a static field, i.e. for the whole JVM, which made
         * every subsequent enrichment stop polling after a single attempt (the first call to the results endpoint
         * usually returns a 202 with no payload).
         */
        keService.setPullResultsSettings(maxTries == null ? -1 : maxTries,
                sleepIntervalMS == null ? -1 : sleepIntervalMS);

    }

}
