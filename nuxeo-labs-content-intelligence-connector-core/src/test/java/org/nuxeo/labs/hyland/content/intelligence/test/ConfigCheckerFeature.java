/*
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
 *     Michael Vachette
 *     Thibaud Arguillere (With the help of Opencode/Claude Opus for the Web UI port from a Studio project)
 */
package org.nuxeo.labs.hyland.content.intelligence.test;

import java.util.Properties;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.junit.Assume;
import org.nuxeo.labs.hyland.content.intelligence.service.CICServiceConstants;
import org.nuxeo.labs.hyland.content.intelligence.service.agents.HylandAgentsServiceImpl;
import org.nuxeo.labs.hyland.content.intelligence.service.contentlake.ContentLakeServiceImpl;
import org.nuxeo.labs.hyland.content.intelligence.service.datacuration.HylandDCServiceImpl;
import org.nuxeo.labs.hyland.content.intelligence.service.discovery.HylandKDServiceImpl;
import org.nuxeo.labs.hyland.content.intelligence.service.enrichment.HylandKEServiceImpl;
import org.nuxeo.labs.hyland.content.intelligence.service.ingest.IngestServiceImpl;
import org.nuxeo.runtime.test.runner.FeaturesRunner;
import org.nuxeo.runtime.test.runner.RunnerFeature;

/**
 * Check the misc expected config parameters are set so a call to Hyland Content Intelligence
 * can be made.
 * also checks for environment variables and convert them to config. parameters, this may be useful
 * when testing quickly, so you can set the following variables:
 * <br>
 * ENRICHMENT:
 * CIC_AUTH_BASE_URL => nuxeo.hyland.cic.auth.baseUrl
 * CIC_ENRICHMENT_BASE_URL => nuxeo.hyland.cic.contextEnrichment.baseUrl
 * CIC_ENRICHMENT_CLIENT_ID => nuxeo.hyland.cic.enrichment.clientId
 * CIC_ENRICHMENT_CLIENT_SECRET => nuxeo.hyland.cic.enrichment.clientSecret
 * <br/>
 * DATA CURATION:
 * CIC_DATA_CURATION_CLIENT_ID => nuxeo.hyland.cic.datacuration.clientId
 * CIC_DATA_CURATION_CLIENT_SECRET => nuxeo.hyland.cic.datacuration.clientSecret
 * CIC_DATA_CURATION_BASE_URL => nuxeo.hyland.cic.dataCuration.baseUrl
 * <br/>
 * DISCOVERY:
 * CIC_DISCOVERY_BASE_URL
 * CIC_DISCOVERY_CLIENT_ID
 * CIC_DISCOVERY_CLIENT_SECRET
 * CIC_DISCOVERY_ENVIRONMENT
 * <br/>
 * AGENT BUILDER
 * CIC_AGENTS_BASE_URL
 * CIC_AGENTS_CLIENT_ID
 * CIC_AGENTS_CLIENT_SECRET
 * <br/>
 * INGESTION:
 * CIC_INGEST_BASE_URL
 * CIC_INGEST_CLIENT_ID
 * CIC_INGEST_CLIENT_SECRET
 * CIC_INGEST_ENVIRONMENT
 * <br/>
 * CONTENT LAKE:
 * CIC_CONTENTLAKE_BASE_URL
 * CIC_CONTENTLAKE_CLIENT_ID
 * CIC_CONTENTLAKE_CLIENT_SECRET
 * CIC_CONTENTLAKE_ENVIRONMENT
 * <br/>
 * These are for unit test only (no config params)
 * CIC_DISCOVERY_UNIT_TEST_AGENT_ID
 * CIC_DISCOVERY_UNIT_TEST_REPO_SOURCE
 * CIC_AGENT_FOR_UNIT_TEST
 * CIC_AGENT_KD_RAG_UNIT_TEST_AGENT_ID
 * CIC_CONTENTLAKE_SOURCE_ID
 * CIC_INGEST_UNIT_TEST_REPO_SOURCE
 *
 * @since 2023
 */
public class ConfigCheckerFeature implements RunnerFeature {

    private static final Logger log = LogManager.getLogger(ConfigCheckerFeature.class);

    // ==========> Auth
    public static final String ENV_CIC_AUTH_BASE_URL = "CIC_AUTH_BASE_URL";

    // ==========> Content Enrichment
    public static final String ENV_CIC_ENRICHMENT_BASE_URL = "CIC_ENRICHMENT_BASE_URL";

    public static final String ENV_CIC_ENRICHMENT_CLIENT_ID = "CIC_ENRICHMENT_CLIENT_ID";

    public static final String ENV_CIC_ENRICHMENT_CLIENT_SECRET = "CIC_ENRICHMENT_CLIENT_SECRET";

    // ==========> Data Curation
    public static final String ENV_CIC_DATA_CURATION_BASE_URL = "CIC_DATA_CURATION_BASE_URL";

    public static final String ENV_CIC_DATA_CURATION_CLIENT_ID = "CIC_DATA_CURATION_CLIENT_ID";

    public static final String ENV_CIC_DATA_CURATION_CLIENT_SECRET = "CIC_DATA_CURATION_CLIENT_SECRET";

    // ==========> Discovery
    public static final String ENV_CIC_DISCOVERY_BASE_URL = "CIC_DISCOVERY_BASE_URL";

    public static final String ENV_CIC_DISCOVERY_CLIENT_ID = "CIC_DISCOVERY_CLIENT_ID";

    public static final String ENV_CIC_DISCOVERY_CLIENT_SECRET = "CIC_DISCOVERY_CLIENT_SECRET";

    public static final String ENV_CIC_DISCOVERY_ENVIRONMENT = "CIC_DISCOVERY_ENVIRONMENT";

    // ==========> Agents (Agent Builder)
    public static final String ENV_CIC_AGENTS_BASE_URL = "CIC_AGENTS_BASE_URL";

    public static final String ENV_CIC_AGENTS_CLIENT_ID = "CIC_AGENTS_CLIENT_ID";

    public static final String ENV_CIC_AGENTS_CLIENT_SECRET = "CIC_AGENTS_CLIENT_SECRET";

    // ==========> Ingest
    public static final String ENV_CIC_INGEST_BASE_URL = "CIC_INGEST_BASE_URL";

    public static final String ENV_CIC_INGEST_CLIENT_ID = "CIC_INGEST_CLIENT_ID";

    public static final String ENV_CIC_INGEST_CLIENT_SECRET = "CIC_INGEST_CLIENT_SECRET";

    public static final String ENV_CIC_INGEST_ENVIRONMENT = "CIC_INGEST_ENVIRONMENT";

    // ==========> Content Lake
    public static final String ENV_CIC_CONTENTLAKE_BASE_URL = "CIC_CONTENTLAKE_BASE_URL";

    public static final String ENV_CIC_CONTENTLAKE_CLIENT_ID = "CIC_CONTENTLAKE_CLIENT_ID";

    public static final String ENV_CIC_CONTENTLAKE_CLIENT_SECRET = "CIC_CONTENTLAKE_CLIENT_SECRET";

    public static final String ENV_CIC_CONTENTLAKE_ENVIRONMENT = "CIC_CONTENTLAKE_ENVIRONMENT";

    // ==========> Other, not config params
    public static final String ENV_CIC_DISCOVERY_UNIT_TEST_AGENT_ID = "CIC_DISCOVERY_UNIT_TEST_AGENT_ID";

    public static final String ENV_CIC_DISCOVERY_UNIT_TEST_REPO_SOURCE = "CIC_DISCOVERY_UNIT_TEST_REPO_SOURCE";

    public static final String ENV_CIC_AGENT_FOR_UNIT_TEST = "CIC_AGENT_FOR_UNIT_TEST";

    public static final String ENV_CIC_AGENT_KD_RAG_UNIT_TEST_AGENT_ID = "CIC_AGENT_KD_RAG_UNIT_TEST_AGENT_ID";

    public static final String ENV_CIC_INGEST_UNIT_TEST_REPO_SOURCE = "CIC_INGEST_UNIT_TEST_REPO_SOURCE";

    public static final String ENV_CIC_CONTENTLAKE_UNIT_TEST_REPO_SOURCE = "CIC_CONTENTLAKE_UNIT_TEST_REPO_SOURCE";

    // ==========
    protected static boolean hasEnrichmentClientInfo = false;

    protected static boolean hasDataCurationClientInfo = false;

    protected static boolean hasDiscoveryClientInfo = false;

    protected static boolean hasAgentsClientInfo = false;

    protected static boolean hasIngestClientInfo = false;

    protected static boolean hasContentLakeClientInfo = false;

    Properties systemProps = null;

    public static boolean hasEnrichmentClientInfo() {
        return hasEnrichmentClientInfo;
    }

    public static boolean hasDataCurationClientInfo() {
        return hasDataCurationClientInfo;
    }

    public static boolean hasDiscoveryClientInfo() {
        return hasDiscoveryClientInfo;
    }

    public static boolean hasAgentsClientInfo() {
        return hasAgentsClientInfo;
    }

    public static boolean hasIngestClientInfo() {
        return hasIngestClientInfo;
    }

    public static boolean hasContentLakeClientInfo() {
        return hasContentLakeClientInfo;
    }

    /**
     * Returns the value of a test fixture environment variable (agent id, repository source, ...), or skips the
     * current test when it is not set. Call it after the {@code has*ClientInfo()} check of the test.
     * <p>
     * The fixtures are not part of the credentials gates: tests used to read them raw, so with the credentials set
     * but a fixture missing, some of them failed against CIC with a null id, and others silently returned and were
     * reported as passed.
     *
     * @since 2025.24
     */
    public static String getFixtureOrSkip(String envVar) {
        String value = System.getenv(envVar);
        Assume.assumeTrue("Missing the " + envVar + " env. variable => ignoring the test",
                StringUtils.isNotBlank(value));
        return value;
    }

    /**
     * Knowledge Discovery documents that a (synchronous) conversation call can take up to 480 seconds, while the
     * plugin's default read timeout is 120 seconds: observed live, a conversation test failing with a
     * {@code SocketTimeoutException} after 120 s although the same call answers in 20 s most of the time.
     *
     * @since 2025.25
     */
    public static final int KD_CONVERSATION_READ_TIMEOUT_MS = 480_000;

    /**
     * Raises {@link CICServiceConstants#HTTP_READ_TIMEOUT_PARAM} to {@link #KD_CONVERSATION_READ_TIMEOUT_MS} for the
     * Knowledge Discovery conversation tests, unless it is explicitly set. The parameter is read on every call.
     *
     * @return the previous value of the system property, to give to {@link #restoreReadTimeout(String)}
     * @since 2025.25
     */
    public static String raiseReadTimeoutForKDConversations() {
        String previous = System.getProperty(CICServiceConstants.HTTP_READ_TIMEOUT_PARAM);
        if (StringUtils.isBlank(previous)) {
            System.setProperty(CICServiceConstants.HTTP_READ_TIMEOUT_PARAM, "" + KD_CONVERSATION_READ_TIMEOUT_MS);
        }
        return previous;
    }

    /**
     * @since 2025.25
     */
    public static void restoreReadTimeout(String previous) {
        if (previous == null) {
            System.clearProperty(CICServiceConstants.HTTP_READ_TIMEOUT_PARAM);
        } else {
            System.setProperty(CICServiceConstants.HTTP_READ_TIMEOUT_PARAM, previous);
        }
    }

    @Override
    public void initialize(FeaturesRunner runner) throws Exception {

        systemProps = System.getProperties();

        boolean hasEndpointAuth = hasProperty(CICServiceConstants.AUTH_BASE_URL_PARAM, ENV_CIC_AUTH_BASE_URL);
        if (!hasEndpointAuth) {
            log.info("Missing CIC Auth endpoint => no tests");
        }

        // ==================================================
        boolean hasEnrichmentBaseUrl = hasProperty(HylandKEServiceImpl.CONTEXT_ENRICHMENT_BASE_URL_PARAM,
                ENV_CIC_ENRICHMENT_BASE_URL);
        if (!hasEnrichmentBaseUrl) {
            log.info("Missing CIC Enrichment Base URL => no enrichment tests");
        }
        boolean hasEnrichmentClientId = hasProperty(HylandKEServiceImpl.ENRICHMENT_CLIENT_ID_PARAM,
                ENV_CIC_ENRICHMENT_CLIENT_ID);
        boolean hasEnrichmentClientSecret = hasProperty(HylandKEServiceImpl.ENRICHMENT_CLIENT_SECRET_PARAM,
                ENV_CIC_ENRICHMENT_CLIENT_SECRET);
        hasEnrichmentClientInfo = hasEndpointAuth && hasEnrichmentBaseUrl && hasEnrichmentClientId
                && hasEnrichmentClientSecret;
        if (!hasEnrichmentClientInfo) {
            log.info("Missing CIC Enrichment Client info => no tests of enricvhment");
        }

        // ==================================================
        boolean hasDataCurationBaseUrl = hasProperty(HylandDCServiceImpl.DATA_CURATION_BASE_URL_PARAM,
                ENV_CIC_DATA_CURATION_BASE_URL);
        if (!hasDataCurationBaseUrl) {
            log.info("Missing CIC Data Curation Base URL => no data curation tests");
        }
        boolean hasDataCurationClientId = hasProperty(HylandDCServiceImpl.DATA_CURATION_CLIENT_ID_PARAM,
                ENV_CIC_DATA_CURATION_CLIENT_ID);
        boolean hasDataCurationClientSecret = hasProperty(HylandDCServiceImpl.DATA_CURATION_CLIENT_SECRET_PARAM,
                ENV_CIC_DATA_CURATION_CLIENT_SECRET);
        hasDataCurationClientInfo = hasEndpointAuth && hasDataCurationBaseUrl && hasDataCurationClientId
                && hasDataCurationClientSecret;
        if (!hasDataCurationClientInfo) {
            log.info("Missing CIC Data Curation Client info => no tests of data curation");
        }

        // ==================================================
        boolean hasDiscoveryBaseUrl = hasProperty(HylandKDServiceImpl.DISCOVERY_BASE_URL_PARAM,
                ENV_CIC_DISCOVERY_BASE_URL);
        if (!hasDiscoveryBaseUrl) {
            log.info("Missing CIC Discovery Base URL => no discovery tests");
        }
        boolean hasDiscoveryClientId = hasProperty(HylandKDServiceImpl.DISCOVERY_CLIENT_ID_PARAM,
                ENV_CIC_DISCOVERY_CLIENT_ID);
        boolean hasDiscoveryClientSecret = hasProperty(HylandKDServiceImpl.DISCOVERY_CLIENT_SECRET_PARAM,
                ENV_CIC_DISCOVERY_CLIENT_SECRET);
        boolean hasDiscoveryEnvironment = hasProperty(HylandKDServiceImpl.DISCOVERY_ENVIRONMENT_PARAM,
                ENV_CIC_DISCOVERY_ENVIRONMENT);
        hasDiscoveryClientInfo = hasEndpointAuth && hasDiscoveryClientId && hasDiscoveryClientSecret
                && hasDiscoveryEnvironment;
        if (!hasDiscoveryClientInfo) {
            log.info("Missing CIC Discovery Client info => no tests of Discovery");
        }

        // ==================================================
        boolean hasAgentsBaseUrl = hasProperty(HylandAgentsServiceImpl.AGENTS_BASE_URL_PARAM, ENV_CIC_AGENTS_BASE_URL);
        if (!hasAgentsBaseUrl) {
            log.info("Missing CIC Agents Base URL => no Agent tests");
        }
        boolean hasAgentsClientId = hasProperty(HylandAgentsServiceImpl.AGENTS_CLIENT_ID_PARAM,
                ENV_CIC_DISCOVERY_CLIENT_ID);
        boolean hasAgentsClientSecret = hasProperty(HylandAgentsServiceImpl.AGENTS_CLIENT_SECRET_PARAM,
                ENV_CIC_DISCOVERY_CLIENT_SECRET);
        hasAgentsClientInfo = hasEndpointAuth && hasAgentsClientId && hasAgentsClientSecret;
        if (!hasAgentsClientInfo) {
            log.info("Missing CIC Agents Client info => no tests of agents");
        }

        // ==================================================
        boolean hasIngestBaseUrl = hasProperty(IngestServiceImpl.INGEST_BASE_URL_PARAM, ENV_CIC_INGEST_BASE_URL);
        if (!hasIngestBaseUrl) {
            log.info("Missing CIC Content Lake Base URL => no Content Lake tests");
        }
        boolean hasIngestClientId = hasProperty(IngestServiceImpl.INGEST_CLIENT_ID_PARAM, ENV_CIC_INGEST_CLIENT_ID);
        boolean hasIngestClientSecret = hasProperty(IngestServiceImpl.INGEST_CLIENT_SECRET_PARAM,
                ENV_CIC_INGEST_CLIENT_SECRET);
        boolean hasIngestEnvironment = hasProperty(IngestServiceImpl.INGEST_ENVIRONMENT_PARAM,
                ENV_CIC_INGEST_ENVIRONMENT);
        hasIngestClientInfo = hasEndpointAuth && hasIngestClientId && hasIngestClientSecret && hasIngestEnvironment;
        if (!hasIngestClientInfo) {
            log.info("Missing CIC Ingest Client info => no tests of Ingest");
        }

        // ==================================================
        boolean hasContentLakeBaseUrl = hasProperty(ContentLakeServiceImpl.CONTENTLAKE_BASE_URL_PARAM,
                ENV_CIC_CONTENTLAKE_BASE_URL);
        if (!hasContentLakeBaseUrl) {
            log.info("Missing CIC Content Lake Base URL => no Content Lake tests");
        }
        boolean hasContentLakeClientId = hasProperty(ContentLakeServiceImpl.CONTENTLAKE_CLIENT_ID_PARAM,
                ENV_CIC_CONTENTLAKE_CLIENT_ID);
        boolean hasContentLakeClientSecret = hasProperty(ContentLakeServiceImpl.CONTENTLAKE_CLIENT_SECRET_PARAM,
                ENV_CIC_CONTENTLAKE_CLIENT_SECRET);
        boolean hasContentLakeEnvironment = hasProperty(ContentLakeServiceImpl.CONTENTLAKE_ENVIRONMENT_PARAM,
                ENV_CIC_CONTENTLAKE_ENVIRONMENT);
        hasContentLakeClientInfo = hasEndpointAuth && hasContentLakeClientId && hasContentLakeClientSecret
                && hasContentLakeEnvironment;
        if (!hasContentLakeClientInfo) {
            log.info("Missing CIC Content Lake Client info => no tests of Content Lake");
        }

    }

    /**
     * Tells whether the configuration parameter is available, either already set as a system property or provided
     * by the environment variable, which is then copied into the system property.
     * <p>
     * An already set system property must count as available: surefire runs every test class in the same JVM by
     * default, so the first class copies the environment variables into the system properties, and the next ones
     * find them there. This method used to return {@code false} in that case, which silently skipped the live tests
     * of every class but the first one.
     */
    protected boolean hasProperty(String property, String envVar) {

        if (StringUtils.isNotBlank(systemProps.getProperty(property))) {
            return true;
        }

        String value = System.getenv(envVar);
        if (StringUtils.isNotBlank(value)) {
            systemProps.put(property, value);
            return true;
        }

        return false;
    }

}
