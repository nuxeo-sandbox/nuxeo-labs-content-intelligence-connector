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
package org.nuxeo.labs.hyland.content.intelligence.automation.discovery;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.json.JSONArray;
import org.json.JSONObject;
import org.nuxeo.ecm.automation.core.annotations.Context;
import org.nuxeo.ecm.automation.core.annotations.Operation;
import org.nuxeo.ecm.automation.core.annotations.OperationMethod;
import org.nuxeo.ecm.automation.core.annotations.Param;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.Blobs;
import org.nuxeo.ecm.core.api.CoreSession;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.core.api.DocumentModelList;
import org.nuxeo.ecm.core.api.impl.DocumentModelListImpl;
import org.nuxeo.ecm.core.schema.SchemaManager;
import org.nuxeo.labs.hyland.content.intelligence.http.ServiceCallResult;
import org.nuxeo.labs.hyland.content.intelligence.service.CICServiceConstants;
import org.nuxeo.labs.hyland.content.intelligence.service.discovery.HylandKDService;
import org.nuxeo.runtime.api.Framework;

/**
 * UI-oriented operation that asks a question to Knowledge Discovery and resolves the documents referenced in the
 * answer to actual Nuxeo documents.
 * <p>
 * Since 2025.25, each call starts a new Knowledge Discovery conversation (Conversation API, synchronous): the
 * single-shot question API it used before (question + polling) was deprecated by Knowledge Discovery. The output is
 * unchanged, plus a {@code status} field.
 * <p>
 * Input: optional {@link DocumentModelList} used as KD context: they are sent as {@code contextObjectIds}, which
 * restricts the answer to these documents. For each document, if the {@code kdinfo:objectId} property exists and is
 * set, it is used as the KD object id; otherwise the document UUID is used.
 * <p>
 * Output: a JSON {@link Blob} with the canonical envelope:
 * <pre>
 * {
 *   "responseCode": 200,
 *   "responseMessage": "OK",
 *   "response": {
 *     "question": "...",
 *     "answer": "...",
 *     "status": "Answered",
 *     "references": [{"uid":"...","title":"..."}, ...],
 *     "noReferencesMessage": "..."
 *   }
 * }
 * </pre>
 * {@code status} is the Knowledge Discovery message status ({@code Answered}, {@code Blocked}, {@code Error}, ...).
 * With {@code Blocked}, {@code answer} holds the refusal returned by Knowledge Discovery.
 * On error (non 2xx) the upstream envelope is returned unchanged.
 *
 * @since 2025.16
 */
@Operation(id = CICKDAskQuestionForUIOp.ID, category = CICServiceConstants.OPERATION_CATEGORY,
        label = "CIC: KD Ask Question (for UI)", description = ""
        + "Asks a question to Knowledge Discovery (a new conversation per call) and resolves the documents referenced"
        + " in the answer to Nuxeo documents."
        + " Input is an optional document list used as KD context: the answer is restricted to these documents"
        + " (kdinfo:objectId is preferred over uuid)."
        + " agentId is optional; if not passed it is read from nuxeo.hyland.cic.discovery.default.agentId."
        + " configName is the name of the XML configuration to use (default: 'default')."
        + " Returns a JSON blob with {responseCode, responseMessage, response:{question, answer, status, references,"
        + " noReferencesMessage}}."
        + " On error the upstream envelope is returned unchanged.")
public class CICKDAskQuestionForUIOp {

    private static final Logger log = LogManager.getLogger(CICKDAskQuestionForUIOp.class);

    public static final String ID = "CIC.KDAskQuestionForUI";

    @Context
    protected CoreSession session;

    @Context
    protected HylandKDService kdService;

    @Param(name = "question", required = true)
    protected String question;

    @Param(name = "agentId", required = false)
    protected String agentId;

    @Param(name = "configName", required = false)
    protected String configName;

    @OperationMethod
    public Blob run() {
        return run(new DocumentModelListImpl());
    }

    @OperationMethod
    public Blob run(DocumentModelList input) {

        // Build KD context object ids from input docs (kdinfo:objectId preferred over uuid)
        ArrayList<String> objKeys = new ArrayList<>();
        if (input != null && !input.isEmpty()) {
            for (DocumentModel doc : input) {
                String kdObjectId = null;
                if (doc.hasSchema("kdinfo")) {
                    Object v = doc.getPropertyValue("kdinfo:objectId");
                    if (v != null) {
                        kdObjectId = v.toString();
                    }
                }
                if (StringUtils.isNotBlank(kdObjectId)) {
                    objKeys.add(kdObjectId);
                } else {
                    objKeys.add(doc.getId());
                }
            }
        }

        // One new conversation per question: the Conversation API replaces the deprecated single-shot flow.
        ServiceCallResult result = kdService.startConversation(configName, agentId, question, objKeys, null, null);

        int responseCode = result.getResponseCode();
        // On error, return the upstream envelope unchanged
        if (responseCode < 200 || responseCode > 299) {
            return Blobs.createJSONBlob(result.toJsonString());
        }

        JSONObject upstream = new JSONObject(result.toJsonString());
        JSONObject upstreamResponse = upstream.optJSONObject("response");
        JSONObject message = upstreamResponse == null ? null : upstreamResponse.optJSONObject("message");
        if (message == null) {
            message = new JSONObject();
        }

        // Resolve references: Nuxeo doc ids extracted (and validated) from message.documentReferences[*].documentId
        List<String> ids = extractReferencedDocIds(message);

        JSONArray references = new JSONArray();
        String noReferencesMessage = "";
        if (!ids.isEmpty()) {
            // Build NXQL: SELECT * FROM Document WHERE ecm:uuid IN (...) [OR kdinfo:objectId IN (...)]
            String idsList = "\"" + String.join("\",\"", ids) + "\"";
            // Exclude proxies, versions and trashed documents, otherwise the same document can be listed
            // several times among the references.
            String nxql = "SELECT * FROM Document WHERE ecm:isProxy = 0 AND ecm:isVersion = 0"
                    + " AND ecm:isTrashed = 0 AND (ecm:uuid IN (" + idsList + ")";
            // Only add kdinfo:objectId clause if the schema is registered
            boolean kdinfoSchemaAvailable = isKdinfoSchemaAvailable();
            if (kdinfoSchemaAvailable) {
                nxql += " OR kdinfo:objectId IN (" + idsList + ")";
            }
            nxql += ")";

            DocumentModelList docs = session.query(nxql);
            for (DocumentModel doc : docs) {
                JSONObject ref = new JSONObject();
                ref.put("uid", doc.getId());
                ref.put("title", doc.getTitle());
                references.put(ref);
            }

            if (docs.isEmpty()) {
                if (ids.size() == 1) {
                    noReferencesMessage = "The document used for reference in the Knowledge Discovery repository is not"
                            + " in this Nuxeo repository.";
                } else {
                    noReferencesMessage = "The " + ids.size()
                            + " documents used for reference in the Knowledge Discovery repository are not in this"
                            + " Nuxeo repository.";
                }
            }
        }

        // Build the new envelope
        JSONObject newResponse = new JSONObject();
        newResponse.put("question", message.optString("question", question));
        newResponse.put("answer", message.opt("answer"));
        newResponse.put("status", message.opt("status"));
        newResponse.put("references", references);
        newResponse.put("noReferencesMessage", noReferencesMessage);

        JSONObject finalEnvelope = new JSONObject();
        finalEnvelope.put("responseCode", responseCode);
        finalEnvelope.put("responseMessage", upstream.opt("responseMessage"));
        finalEnvelope.put("response", newResponse);

        return Blobs.createJSONBlob(finalEnvelope.toString());
    }

    /**
     * Returns the Nuxeo document ids referenced by a Knowledge Discovery conversation message, from its
     * {@code documentReferences[*].documentId}, without duplicates and in order.
     * <p>
     * The ids come from Knowledge Discovery and are concatenated into an NXQL query, so they are untrusted input:
     * only canonical UUIDs ({@code UUID.fromString} round trip) are kept, everything else is logged and skipped.
     *
     * @param message the {@code message} object of a start/continue conversation response, may be null
     * @return the ids, never null
     * @since 2025.25
     */
    public static List<String> extractReferencedDocIds(JSONObject message) {

        List<String> ids = new ArrayList<>();
        JSONArray documentReferences = message == null ? null : message.optJSONArray("documentReferences");
        if (documentReferences == null) {
            return ids;
        }

        for (int i = 0; i < documentReferences.length(); i++) {
            JSONObject oneRef = documentReferences.optJSONObject(i);
            String documentId = oneRef == null ? null : oneRef.optString("documentId", null);
            if (StringUtils.isBlank(documentId)) {
                continue;
            }
            String docId = extractNuxeoDocID(documentId);
            // Validate as UUID to avoid NXQL injection (KD-controlled input)
            if (!isCanonicalUUID(docId)) {
                log.warn("Skipping non-UUID documentId from KD response: {}", docId);
                continue;
            }
            if (!ids.contains(docId)) {
                ids.add(docId);
            }
        }

        return ids;
    }

    /**
     * {@code UUID.fromString} alone is lenient (it accepts {@code "1-2-3-4-5"}), hence the round trip check.
     */
    protected static boolean isCanonicalUUID(String value) {
        try {
            return UUID.fromString(value).toString().equalsIgnoreCase(value);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Extracts the Nuxeo document id from a Knowledge Discovery object id.
     * <p>
     * KD ids are built as {@code <source>__<uuid>}, so the id is the <b>last</b> segment. Taking
     * {@code parts[1]} returned the wrong fragment whenever the source itself contained {@code __} — harmless in
     * practice, since the caller validates the result as a UUID and skips it, but it silently lost the reference.
     */
    protected static String extractNuxeoDocID(String objectId) {
        String[] parts = objectId.split("__");
        return parts.length > 1 ? parts[parts.length - 1] : parts[0];
    }

    /**
     * Checks whether the {@code kdinfo} schema is registered in this runtime. When the
     * schema is not deployed (default in this plugin), references are resolved only via
     * {@code ecm:uuid}.
     */
    protected boolean isKdinfoSchemaAvailable() {
        SchemaManager sm = Framework.getService(SchemaManager.class);
        return sm != null && sm.getSchema("kdinfo") != null;
    }

}
