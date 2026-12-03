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

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.nuxeo.labs.hyland.content.intelligence.http.ServiceCallResult;
import org.nuxeo.labs.hyland.content.intelligence.service.discovery.HylandKDServiceImpl;
import org.nuxeo.runtime.test.runner.Features;
import org.nuxeo.runtime.test.runner.FeaturesRunner;
import org.nuxeo.runtime.test.runner.RuntimeFeature;

/**
 * Polling logic of {@link HylandKDServiceImpl#getAnswer}, run offline: the KD responses are scripted by overriding
 * {@code invokeDiscovery}, and the sleep between attempts is skipped.
 *
 * @since 2025.24
 */
@RunWith(FeaturesRunner.class)
@Features(RuntimeFeature.class)
public class TestHylandKDGetAnswerPolling {

    /** Returns the scripted responses in order, repeating the last one, and counts the calls and sleeps. */
    protected static class ScriptedKDService extends HylandKDServiceImpl {

        protected final Deque<ServiceCallResult> responses = new ArrayDeque<>();

        protected int calls;

        protected int sleeps;

        protected ScriptedKDService(ServiceCallResult... scripted) {
            for (ServiceCallResult r : scripted) {
                responses.add(r);
            }
        }

        @Override
        public ServiceCallResult invokeDiscovery(String configName, String httpMethod, String endpoint,
                String jsonPayload, Map<String, String> extraHeaders) {
            calls++;
            return responses.size() > 1 ? responses.poll() : responses.peek();
        }

        @Override
        protected void sleepBetweenPullAttempts() {
            sleeps++;
        }

        protected int maxTries() {
            return pullResultsMaxTries;
        }
    }

    protected static ServiceCallResult answer(String completeness, String answer) {
        JSONObject body = new JSONObject().put("responseCompleteness", completeness);
        if (answer != null) {
            body.put("answer", answer);
        }
        return new ServiceCallResult(body.toString(), 200, "OK");
    }

    /**
     * KD answers {@code "responseCompleteness": "Error"} on the legacy Q&A flow and never turns it into an answer:
     * polling used to go on for all the attempts (25 x 5 s by default) for nothing.
     */
    @Test
    public void shouldStopPollingOnErrorCompleteness() {
        ScriptedKDService kd = new ScriptedKDService(new ServiceCallResult("{}", 404, "Not Found"),
                answer("submitted", null), answer("Error", null));

        ServiceCallResult result = kd.getAnswer(null, "some-question-id", null);

        assertEquals(3, kd.calls);
        assertEquals(2, kd.sleeps);
        assertEquals("Error", result.getResponseAsJSONObject().getString("responseCompleteness"));
    }

    @Test
    public void shouldStopPollingOnCompleteAnswer() {
        ScriptedKDService kd = new ScriptedKDService(answer("submitted", null),
                answer("Complete", "The answer"));

        ServiceCallResult result = kd.getAnswer(null, "some-question-id", null);

        assertEquals(2, kd.calls);
        assertEquals("The answer", result.getResponseAsJSONObject().getString("answer"));
    }

    @Test
    public void shouldKeepPollingWhileSubmitted() {
        ScriptedKDService kd = new ScriptedKDService(answer("submitted", null));

        kd.getAnswer(null, "some-question-id", null);

        assertEquals(kd.maxTries(), kd.calls);
        // No sleep after the last attempt
        assertEquals(kd.maxTries() - 1, kd.sleeps);
    }
}
