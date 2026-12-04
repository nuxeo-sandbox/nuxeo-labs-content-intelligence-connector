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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import jakarta.inject.Inject;

import org.apache.commons.lang3.StringUtils;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Assert;
import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.nuxeo.common.utils.FileUtils;
import org.nuxeo.ecm.automation.AutomationService;
import org.nuxeo.ecm.automation.OperationContext;
import org.nuxeo.ecm.automation.core.util.BlobList;
import org.nuxeo.ecm.automation.test.AutomationFeature;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.CoreSession;
import org.nuxeo.ecm.core.api.impl.blob.FileBlob;
import org.nuxeo.labs.hyland.content.intelligence.automation.enrichment.HylandKEEnrichOp;
import org.nuxeo.labs.hyland.content.intelligence.automation.enrichment.HylandKEEnrichSeveralOp;
import org.nuxeo.labs.hyland.content.intelligence.http.ServiceCallResult;
import org.nuxeo.labs.hyland.content.intelligence.service.enrichment.HylandKEService;
import org.nuxeo.runtime.test.runner.Deploy;
import org.nuxeo.runtime.test.runner.Features;
import org.nuxeo.runtime.test.runner.FeaturesRunner;


/**
 * Important: Calls to the service assert the response code is 200, but it could fiail if the service,
 * for example, is not available, or takes a lot of time to process the request.
 * => This maybe should be changed to a simple test + log.
 */
@RunWith(FeaturesRunner.class)
@Features({ AutomationFeature.class, ConfigCheckerFeature.class })
@Deploy("nuxeo-hyland-content-intelligence-connector-core")
public class TestHylandKEEnrichOp {

    @Inject
    protected CoreSession session;

    @Inject
    protected AutomationService automationService;

    @Inject
    protected HylandKEService hylandKEService;

    @Test
    public void shouldEnrichBlob() throws Exception {

        Assume.assumeTrue("No configuration parameters set => ignoring the test",
                ConfigCheckerFeature.hasEnrichmentClientInfo());

        OperationContext ctx = new OperationContext(session);

        File f = FileUtils.getResourceFileFromContext(TestHylandKEDCService.TEST_IMAGE_PATH);
        Blob blob = new FileBlob(f);
        blob.setMimeType(TestHylandKEDCService.TEST_IMAGE_MIMETYPE);
        blob.setFilename(f.getName());
        ctx.setInput(blob);

        Map<String, Object> params = new HashMap<>();
        params.put("actions", "imageDescription,imageEmbeddings,imageClassification");
        params.put("classes", "Disney,DC Comics,Marvel");
        // No similarMetadat in this test

        Blob result = (Blob) automationService.run(ctx, HylandKEEnrichOp.ID, params);
        Assert.assertNotNull(result);

        JSONObject resultJson = new JSONObject(result.getString());
        // Chekc HTTP call
        int responseCode = resultJson.getInt("responseCode");
        assertEquals(200, responseCode);

        // Now check service results
        JSONObject response = resultJson.getJSONObject("response");
        String status = response.getString("status");
        assertNotEquals("FAILURE", status); // We accept PARTIAL_FAILURE

        JSONArray results = response.getJSONArray("results");
        JSONObject theResult = results.getJSONObject(0);

        // ==========> Description
        JSONObject descriptionJson = theResult.getJSONObject("imageDescription");
        if (descriptionJson.getBoolean("isSuccess")) {
            String description = descriptionJson.getString("result");
            // We should have at least "Mickey"
            assertTrue(description.toLowerCase().indexOf("mickey") > -1);
        }

        // ==========> Embeddings
        JSONObject embeddingsJson = theResult.getJSONObject("imageEmbeddings");
        if (embeddingsJson.getBoolean("isSuccess")) {
            JSONArray embeddings = embeddingsJson.getJSONArray("result");
            assertTrue(embeddings.length() == 1024);
        }

        // ==========> Classification
        JSONObject classificationJson = theResult.getJSONObject("imageClassification");
        if (classificationJson.getBoolean("isSuccess")) {
            String classification = classificationJson.getString("result");
            assertEquals("disney", classification.toLowerCase());
        }
    }

    @Test
    public void shouldEnrichBlobWithInstructions() throws Exception {

        Assume.assumeTrue("No configuration parameters set => ignoring the test",
                ConfigCheckerFeature.hasEnrichmentClientInfo());

        hylandKEService.setPullResultsSettings(20, 0);

        OperationContext ctx = new OperationContext(session);

        File f = FileUtils.getResourceFileFromContext(TestHylandKEDCService.TEST_IMAGE_PATH);
        Blob blob = new FileBlob(f);
        blob.setMimeType(TestHylandKEDCService.TEST_IMAGE_MIMETYPE);
        blob.setFilename(f.getName());

        // Set operation params and input
        ctx.setInput(blob);

        Map<String, Object> params = new HashMap<>();
        params.put("actions", "imageDescription,imageClassification");
        params.put("classes", "Disney,DC Comics,Marvel,Special");

        JSONObject instructions = new JSONObject();
        JSONObject descriptionInstructions = new JSONObject();
        /*
         * A language request rather than "end the description with the exact words '...'": asking the model to output
         * literal text is sometimes rejected by KE's Prompt Attack guardrail (GuardrailViolation), and the test then
         * passed while checking nothing.
         */
        descriptionInstructions.put("requirement", "Write the description in French.");
        instructions.put("imageDescription", descriptionInstructions);
        JSONObject classificationInstructions = new JSONObject();
        classificationInstructions.put("requirement",
                "Carefully examine the colors in the image. If you find at least one Disney character, then set the"
                        + " class to 'Special'");
        instructions.put("imageClassification", classificationInstructions);
        params.put("instructionsV2JsonStr", instructions.toString());

        // Run
        Blob result = (Blob) automationService.run(ctx, HylandKEEnrichOp.ID, params);
        Assert.assertNotNull(result);

        JSONObject resultJson = new JSONObject(result.getString());
        // Chekc HTTP call
        int responseCode = resultJson.getInt("responseCode");
        assertEquals(200, responseCode);

        // Now check service results
        JSONObject response = resultJson.getJSONObject("response");
        String status = response.getString("status");
        assertNotEquals("FAILURE", status); // We accept PARTIAL_FAILURE

        JSONArray results = response.getJSONArray("results");
        JSONObject theResult = results.getJSONObject(0);

        // ==========> Description
        // Mandatory success: a rejected instruction used to make the test pass while asserting nothing.
        JSONObject descriptionJson = theResult.getJSONObject("imageDescription");
        assertTrue("imageDescription failed: " + descriptionJson.opt("error"), descriptionJson.getBoolean("isSuccess"));
        String description = descriptionJson.getString("result");
        // We should have at least "Mickey"
        assertTrue(description, description.toLowerCase().indexOf("mickey") > -1);
        // Instructions followed
        assertTrue("Not in French: " + description, looksFrench(description));

        // ==========> Classification
        JSONObject classificationJson = theResult.getJSONObject("imageClassification");
        assertTrue("imageClassification failed: " + classificationJson.opt("error"),
                classificationJson.getBoolean("isSuccess"));
        String classification = classificationJson.getString("result");
        assertEquals("special", classification.toLowerCase());
    }

    /**
     * Crude language check, enough to tell a French text from an English one: at least 3 distinct common French
     * function words.
     */
    protected static boolean looksFrench(String text) {
        var markers = Set.of("le", "la", "les", "un", "une", "des", "du", "et", "est", "avec", "dans", "sur");
        Set<String> found = new HashSet<>();
        for (String word : text.toLowerCase().split("[^\\p{L}]+")) {
            if (markers.contains(word)) {
                found.add(word);
            }
        }
        return found.size() >= 3;
    }

    @Test
    public void shouldEnrichBlobWithInstructionsAndMaxWords() throws Exception {

        Assume.assumeTrue("No configuration parameters set => ignoring the test",
                ConfigCheckerFeature.hasEnrichmentClientInfo());

        hylandKEService.setPullResultsSettings(20, 0);

        OperationContext ctx = new OperationContext(session);

        File f = FileUtils.getResourceFileFromContext(TestHylandKEDCService.TEST_IMAGE_PATH);
        Blob blob = new FileBlob(f);
        blob.setMimeType(TestHylandKEDCService.TEST_IMAGE_MIMETYPE);
        blob.setFilename(f.getName());

        // Set operation params and input
        ctx.setInput(blob);

        Map<String, Object> params = new HashMap<>();
        params.put("actions", "imageDescription");

        JSONObject instructions = new JSONObject();
        JSONObject descriptionInstructions = new JSONObject();
        /*
         * Keep this a plain descriptive request. The previous wording asked the model to insert literal text in its
         * output ("add to the description the exact words '(Black in there)'"), which KE's Prompt Attack guardrail
         * rejects as a prompt injection (GuardrailViolation, status FAILURE), not on every call.
         */
        descriptionInstructions.put("requirement",
                "Describe the colors visible in the image, including any black areas.");
        instructions.put("imageDescription", descriptionInstructions);
        params.put("instructionsV2JsonStr", instructions.toString());

        JSONObject extraPayload = new JSONObject();
        extraPayload.put("maxWordCount", 100);
        params.put("extraJsonPayloadStr", extraPayload.toString());

        // Run
        Blob result = (Blob) automationService.run(ctx, HylandKEEnrichOp.ID, params);
        Assert.assertNotNull(result);

        JSONObject resultJson = new JSONObject(result.getString());
        // Chekc HTTP call
        int responseCode = resultJson.getInt("responseCode");
        assertEquals(200, responseCode);

        // Now check service results
        JSONObject response = resultJson.getJSONObject("response");
        String status = response.getString("status");
        assertNotEquals("FAILURE", status); // We accept PARTIAL_FAILURE

        JSONArray results = response.getJSONArray("results");
        JSONObject theResult = results.getJSONObject(0);

        // ==========> Description
        JSONObject descriptionJson = theResult.getJSONObject("imageDescription");
        if (descriptionJson.getBoolean("isSuccess")) {
            String description = descriptionJson.getString("result");
            // We should have at least "Mickey"
            assertTrue(description.toLowerCase().indexOf("mickey") > -1);
            // Instructions followed: the colors, black included, are described
            assertTrue(description.toLowerCase().indexOf("black") > -1);

            // Apache split words.
            // Assume a 30% margin in number of words
            assertTrue(StringUtils.split(description).length < 130);
        }

    }

    @Test
    public void shouldEnrichSeveralBlobs() throws Exception {

        Assume.assumeTrue("No configuration parameters set => ignoring the test",
                ConfigCheckerFeature.hasEnrichmentClientInfo());

        File f1 = FileUtils.getResourceFileFromContext(TestHylandKEDCService.TEST_IMAGE_PATH);
        Blob blob1 = new FileBlob(f1);
        blob1.setMimeType(TestHylandKEDCService.TEST_IMAGE_MIMETYPE);
        blob1.setFilename(f1.getName());

        File f2 = FileUtils.getResourceFileFromContext(TestHylandKEDCService.TEST_OTHER_IMAGE_PATH);
        Blob blob2 = new FileBlob(f2);
        blob2.setMimeType(TestHylandKEDCService.TEST_OTHER_IMAGE_MIMETYPE);
        blob2.setFilename(f2.getName());

        BlobList blobs = new BlobList();
        blobs.add(blob1);
        blobs.add(blob2);

        OperationContext ctx = new OperationContext(session);
        ctx.setInput(blobs);
        Map<String, Object> params = new HashMap<>();
        params.put("actions", "imageDescription");
        params.put("sourceIds", "12345,67890");
        // no classes in this test
        // No similarMetadat in this test

        Blob resultBlob = (Blob) automationService.run(ctx, HylandKEEnrichSeveralOp.ID, params);
        Assert.assertNotNull(resultBlob);

        ServiceCallResult result = new ServiceCallResult(resultBlob.getString());
        assertNotNull(result);

        // Expecting HTTP OK
        assertTrue(result.callWasSuccesful());

        JSONArray mapping = result.getObjectKeysMapping();
        assertNotNull(mapping);
        assertEquals(2, mapping.length());
        // And we have our IDs
        assertTrue(TestHylandKEDCService.hasValueInJSONArray(mapping, "sourceId", "12345"));
        assertTrue(TestHylandKEDCService.hasValueInJSONArray(mapping, "sourceId", "67890"));

        JSONObject responseJson = result.getResponseAsJSONObject();
        String status = responseJson.getString("status");
        // We accept PARTIAL FAILURE.
        assertNotEquals("FAILURE", status);

        JSONArray results = responseJson.getJSONArray("results");
        assertTrue(results.length() == 2);

        // Check we have a description with the correct object Mapping
        results.forEach(oneResult -> {
            JSONObject resultObj = (JSONObject) oneResult;

            JSONObject descriptionObj = resultObj.getJSONObject("imageDescription");
            assertNotNull(descriptionObj);

            boolean isSuccess = descriptionObj.getBoolean("isSuccess");
            if (isSuccess) {
                String objectKey = resultObj.getString("objectKey");
                // Must exists in the returned mapping
                assertTrue(TestHylandKEDCService.hasValueInJSONArray(mapping, "objectKey", objectKey));
            }
        });

    }
}
