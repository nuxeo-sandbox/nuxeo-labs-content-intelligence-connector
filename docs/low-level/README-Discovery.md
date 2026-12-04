# nuxeo-labs-content-intelligence-connector: Knowledge Discovery

> [!IMPORTANT]
> This document is part of the **low-level API doc set** (see [docs/low-level/README.md](./README.md)). It describes operations that call the Hyland CIC APIs directly. For the higher-level Web UI buttons / `CIC.*` operations introduced in 2025.16, see the [main README](../../README.md).

This part of the plugin connects a [Nuxeo](https://www.hyland.com/solutions/products/nuxeo-platform) application to [**Hyland Content Intelligence**](https://www.hyland.com/en/solutions/products/hyland-content-intelligence) and leverages its [**Knowledge Discovery**](https://hyland.github.io/ContentIntelligence-Docs/KnowledgeDiscovery) APIs.

It provides two kinds of operations handling the calls to the service (see details for each operation below):

* For ease of use, High-level operations (`HylandKnowledgeDiscovery.getAllAgents` and the Conversation operations) that perform all the different individual calls required to get the answer from the service. No need to know the exact endpoints and JSON payload, etc.
* A low-level operation, `HylandKnowledgeDiscovery.Invoke`, that calls the service and returns the JSON response without adding any logic. This is for flexibility: When/if Hyland Content Intelligence adds new endpoints, and/or adds/changes endpoint expected payload, no need to wait for a new version of the plugin, just modify the caller (in most of our usages, Nuxeo Studio project and JavaScript Automation).

> [!WARNING]
> Since 2025.25, `HylandKnowledgeDiscovery.askQuestionAndGetAnswer` is **deprecated** and no longer calls the service: Knowledge Discovery deprecated its single-shot question API (`POST /agent/agents/{agentId}/questions`, then polling `GET /qna/questions/{questionId}/answer`). Use `HylandKnowledgeDiscovery.startConversation` instead, see [below](#hylandknowledgediscoveryaskquestionandgetanswer-deprecated).

> [!NOTE]
>In all cases, the plugin handles authentication, you never need to handle it (see below).

<br>

## Usage

See `Common/Shared Usage` in the main [README](./README.md).

To summarize, every call returns a Blob, stringified JSON object that has at least 3 fields:

* `responseCode`: Integer, the HTTP code returned by the service (should be 200)
* `responseMessage`: String, the HTTP message returned by the service. Should be "OK",
* `response`: String. The JSON String as returned by the service, with no alteration.

> [!TIP]
> To get this JSON string, you must first call the getString() method on the returned blob.

### Displaying a Conversation Dialog

The plugin contains a full element displaying a conversation with an agent. User selects the agent and starts asking question.

You can find the element at [./UI-Examples/kd-conversation.html](./UI-Examples/kd-conversation.html)

You can just import the element in your Studio project and then use it wherever you need, with the visibility filter you need.

**WARNING** The element expects that _you_ provide a JS Chain, `javascript.getAvailableAgents`, that returns a JSON array of agents. For example;

```json
[ {
    "title": "HR",
    "agentId": "123456-7890-..."
  },{
    "title": "IT",
    "agentId": "abcdef-1234-..."
  },
  . . .
]
```

You can tune the element as you want, change the operation used, maybe always call the same agent, etc.: This element is an example of using the operations provided to have a conversation maintaining the context.

#### Companion Script: `kd-conversation-libs.js`

The element relies on a companion file, [`./UI-Examples/kd-conversation-libs.js`](./UI-Examples/kd-conversation-libs.js), which must also be added to your Studio project. This script dynamically loads two external libraries at runtime:

* [**marked.js**](https://github.com/markedjs/marked) (MIT license) -- Converts the markdown returned by the agent into HTML for display in the chat.
* [**DOMPurify**](https://github.com/cure53/DOMPurify) (Apache/MPL license) -- Sanitizes the rendered HTML to prevent XSS. Although answers come from the Hyland Content Intelligence Cloud API (not arbitrary user input), `marked.parse()` does not sanitize its output, so DOMPurify ensures no dangerous tags or attributes are injected into the DOM.

The loading code is kept in a separate `.js` file because Nuxeo Studio Designer's HTML validator rejects `document.createElement('script')` inside a `<script>` block.

If either library fails to load (e.g., no internet access, CDN unavailable), the element falls back gracefully to plain text rendering with escaped HTML and line breaks.

<br>

## Sending Documents to CIC Knowledge Discovery: About Nuxeo HxAI connector

Before asking a quesiton or handling agents from within Nuxeo, you must:

* Have an application ID/Secret and at least one source repository and one agent already setup, all with the correct permissions
* Install on your Nuxeo server the [**Nuxeo HxAI connector**](https://doc.nuxeo.com/nxdoc/2023/nuxeo-connector-content-intelligence/) plugin, which you use for sending documents to the service?

> [!TIP]
> The UUID of the documents sent is stored as the `objectId` in the service and can be used in the `contextObjectIds` optional parameter in some operations.

> [!IMPORTANT]
> This plugin (fully supported) is a bit misnamed, as all it does (an this is a lot, see the documentation with all the available options) is sending your nuxeo documents (binaries/metadata) to the service, but the whole Discovery part of `nuxeo-labs-content-intelligence-connector` has no meaning without files being sent there, to be used for answering questions.
> 
> All the examples assume you have an application, a repository, at least an agent, and at least some files have been sent to CIC.

<br>

## Nuxeo Configuration Parameters and Service Contributions

The service for calling the CIC Discovery service is configurable: You can contribute several XML extensions, each with a different `name`, then use this `name` when calling one of the operations. The plugin will then authenticate and connect to a `baseUrl` using the specified configuration.

The plugin provides a `"default"` configuration, that uses the following configuration parameters that you should set in nuxeo.conf if you want to call only one possible application in Hyland Content Intelligence Cloud.

#### Configuration Parameters

* `nuxeo.hyland.cic.auth.baseUrl`: The authentication endpoint. The plugin adds the "/connect/token" final path. So your URL is something like `https://auth.etc.etc.hyland.com/idp` (This is the same parameter as for Knowledge Enrichment)
* `nuxeo.hyland.cic.discovery.baseUrl`: The Discovery base URL.
* `nuxeo.hyland.cic.discovery.auth.grantType`: The grant type (default `"client_credentials"` in default configuration)
* `nuxeo.hyland.cic.discovery.auth.scope`: Tge scope when authenticating.
  * This value changes, sometime abruptly, so check CIC announcment and check this first when your calls start to fail with authentication error.
  * As default value may often change we don't put it in README, see latest default values at `service-discovery-contrib.xml`
* `nuxeo.hyland.cic.discovery.clientId`: Your Discovery clientId
* `nuxeo.hyland.cic.discovery.clientSecret`: Your Discovery client secret
* `nuxeo.hyland.cic.discovery.environment`: The environment
* `nuxeo.hyland.cic.discovery.hxpApp` (since 2025.25): The value of the `Hxp-App` header sent on every call. Default `hxai-discovery` (legacy Knowledge Discovery). Hyland documents `cin-ece-kd` for ECE-powered Knowledge Discovery, with `nuxeo.hyland.cic.discovery.auth.scope=hxp`. The `extraHeadersJsonStr` parameter of the operations still overrides it for one call.

The following are not part of the configurable service:
* `nuxeo.hyland.cic.discovery.default.sourceId`: The source ID to use when none is passed as a parameter
* `nuxeo.hyland.cic.discovery.default.agentId`: The Agent ID to use when none is passed as a parameter

> [!NOTE]
> `nuxeo.hyland.cic.discovery.pullResultsMaxTries` and `nuxeo.hyland.cic.discovery.pullResultsSleepInterval` were removed in 2025.25, with the polling of the deprecated single-shot question API: the Conversation API answers synchronously. A leftover `nuxeo.conf` entry is simply ignored.

#### XML Contribution

You can contribute the `"knowledgeDiscovery"` point of the `"org.nuxeo.labs.hyland.content.intelligence.HylandKDService"` service.

> [!TIP]
> If you plan to use only one CIC app, you don't need to contribute XML, you just set the nuxeo.conf parameters values

Here is the `"default"` contribution.

```xml
<!-- Default contributions use configuration parameters -->
<extension
  target="org.nuxeo.labs.hyland.content.intelligence.HylandKDService"
  point="knowledgeDiscovery">
  <knowledgeDiscovery>
    <name>default</name>
    <authenticationBaseUrl>${nuxeo.hyland.cic.auth.baseUrl:=}</authenticationBaseUrl>
    <baseUrl>${nuxeo.hyland.cic.discovery.baseUrl:=}</baseUrl>
    <tokenGrantType>${nuxeo.hyland.cic.discovery.auth.grantType:=client_credentials}</tokenGrantType>
    <tokenScope>${nuxeo.hyland.cic.discovery.auth.scope:=hxp hxp.integrations environment_authorization iam.jti-capture}</tokenScope>
    <clientId>${nuxeo.hyland.cic.discovery.clientId:=}</clientId>
    <clientSecret>${nuxeo.hyland.cic.discovery.clientSecret:=}</clientSecret>
    <environment>${nuxeo.hyland.cic.discovery.environment:=}</environment>
    <!-- Hxp-App header: hxai-discovery (legacy KD) or cin-ece-kd (ECE-powered KD, use the "hxp" tokenScope). -->
    <hxpApp>${nuxeo.hyland.cic.discovery.hxpApp:=hxai-discovery}</hxpApp>
  </knowledgeDiscovery>
</extension>
```

You could, for example, add more, like:

```xml
<extension
  target="org.nuxeo.labs.hyland.content.intelligence.HylandKDService"
  point="knowledgeDiscovery">
  <knowledgeDiscovery>
    <name>myOtherApp</name>
    <authenticationBaseUrl>${nuxeo.hyland.cic.auth.baseUrl:=}</authenticationBaseUrl>
    <baseUrl>https://other.app.for.hyland.discovery.com</baseUrl>
    <tokenGrantType>${nuxeo.hyland.cic.discovery.auth.grantType:=client_credentials}</tokenGrantType>
    <tokenScope>hxp</tokenScope>
    <clientId>456123-abcdef-etc. . .</clientId>
    <clientSecret>765839-rtuklj-etc. . .</clientSecret>
    <environment>someenv-abcdef-123456-etc. . .</environment>
    <!-- This one is an ECE-powered Knowledge Discovery -->
    <hxpApp>cin-ece-kd</hxpApp>
  </knowledgeDiscovery>
</extension>
```
Now, when calling one of the misc.operations, you can pass "myOtherApp" in the `configName` parameter.

> [!TIP]
> When you pass no value (`null` or `""`), the code uses the `"default"` configuration.


#### Error-Check
At startup, if some key parameters are missing (client ID, base URL, …), the plugin logs a WARN. For example, if you do not provide a Knowledge Discovery clientId:

```
No configuration found for Knowledge Discovery. Calls, if any, will fail.
```

## Authentication to the Service

This part is always handled by the plugin, using the different info provided in the configuration parameters (auth. end point + grantType + scope + clientId + clientSecret + environement).

The service returns a token valid a certain time: The plugin handles this timeout (so as to avoid requesting a token at each call, saving some loads)


## Operations

> [!TIP]
> Check in CIC Discovery documentation the type of files accepted by the service (pdf, ...), and convert if needed
> See [JS Automation Examples](./README-Discovery-JS-Automation-Examples.md))

### Agents and low-level Operations
* `HylandKnowledgeDiscovery.getAllAgents`
* `HylandKnowledgeDiscovery.Invoke`
* `HylandKnowledgeDiscovery.askQuestionAndGetAnswer`: **deprecated**, see below

### Conversation Operations
* `HylandKnowledgeDiscovery.startConversation`
* `HylandKnowledgeDiscovery.continueConversation`
* `HylandKnowledgeDiscovery.conversationFeedback`


### `HylandKnowledgeDiscovery.getAllAgents`

A high level operation that gets a list of all agents

* Input: `void`
* Output: `Blob`, a JSON blob
* Parameters
  * `extraHeadersJsonStr`: String optional. A JSON object as string, with more headers than the one sent byt the plugin, allowing for extra tuning if needed
  * `configName`: String, optional. The name of the XML contribution to use for baseUrl, clientId, etc. If not passed, the plugin uses `"default"`.

The operation calls the service and returns a JSON Blob, that contains the object described in `Common/Shared Usage` in the main [README](./README.md)

> [!NOTE]
> Reminder: To get the JSON string from this blob, you must call its `getString()` method (see example below). Then you can `JSON.parse` this string

#### Example:
```javascript
// input type: void
// output type: blob
function run(input, params) {
  var result = HylandKnowledgeDiscovery.getAllAgents(null, {});
  var jsonStr = result.getString();
  var json = JSON.parse(jsonStr);
  if(json.responseCode === 200) {
    // Example: loop on all agents. In this call, "response" is an array of objects
    json.response.forEach(function(oneAgent) {
      // . . . do something with oneAgent . . .
    });
  }

  Console.log("\n\n" + result.getString());
}
```

The returned JSON is something like:

```
{
  "responseCode": 200,
  "responseMessage": "OK",
  "response": [{
      "modelName": "llama3211b",
      "name": "Nuxeo HR Policies",
		  "instructions": null,
      "description": ". . ."
      //. . . more properties . . .
    },
    //. . . more agents . . .
  ]
}
```

### `HylandKnowledgeDiscovery.askQuestionAndGetAnswer` (deprecated)

> [!WARNING]
> **Deprecated since 2025.25.** Knowledge Discovery deprecated the single-shot question API this operation used (send the question, then poll for the answer) in favor of its Conversation API. The operation is kept, with its ID and parameters (all optional now), so that existing chains and scripts still load, but **it no longer calls the service**: it always returns

```
{
  "responseCode": 410,
  "responseMessage": "HylandKnowledgeDiscovery.askQuestionAndGetAnswer is deprecated and no longer calls Knowledge Discovery, ...",
  "response": {}
}
```

#### Migrating to `HylandKnowledgeDiscovery.startConversation`

Starting a new conversation for each question gives the same one-shot behavior, synchronously (no polling). The `agentId`, `question` and `contextObjectIdsJsonArrayStr` parameters are the same. In the result, the answer moves from `response.answer` to `response.message.answer`, and the referenced documents from `response.objectReferences[].objectId` to `response.message.documentReferences[].documentId`. `responseCompleteness: "Complete"` becomes `message.status: "Answered"` (other values: `Blocked`, `Error`, `Submitted`, `Unspecified`).

```javascript
// The input is a list of documents previously sent to CIC: the answer is restricted to them.
// input type: documents
// output type: blob
function run(input, params) {

  var objKeys, result, json, i;

  // The ids are the Nuxeo document UUIDs, as sent to CIC
  objKeys = [];
  if(input && input.length) {
    for(i = 0; i < input.length; i++) {
      objKeys.push(input.get(i).id);
    }
  }

  // No agentId: using nuxeo.hyland.cic.discovery.default.agentId
  result = HylandKnowledgeDiscovery.startConversation(
    null, {
      "question": "How many contracts are in EMEA for the ACME company?",
      "contextObjectIdsJsonArrayStr": JSON.stringify(objKeys)
    }
  );
  json = JSON.parse(result.getString());
  if(json.responseCode === 200 && json.response.message.status === "Answered") {
    Console.log(json.response.message.answer);
  }

  return result;
}
```

<br>

### `HylandKnowledgeDiscovery.Invoke`

A hilowgh level operation that calls CIC Knowledge Discovery Service API

* Input: `void`
* Output: `Blob`, a JSON blob
* Parameters
  * `httpMethod`: String required. the method to use ("GET", "POST", etc.)
  * `endpoint`: String, required. The endpoint to call. This will be added to `nuxeo.hyland.cic.discovery.baseUrl`. "/agent/agents" for example
  * `jsonPayloadStr`: String, optional. A JSON object as string, containing the JSON payload as expected by the endpoint
  * `extraHeadersJsonStr`: String optional. A JSON object as string, with more headers than the one sent byt the plugin, allowing for extra tuning if needed
  * `configName`: String, optional. The name of the XML contribution to use for baseUrl, clientId, etc. If not passed, the plugin uses `"default"`.

The operation calls the endpoint service and returns the raw result. You have to handle the HTTP return code (202 - not 200 - when sending a quesiton for example), check all is OK, process the result, maybe do another call, etc.

This operation allows for maximum flexibility, to adapt to the service in case new API is added, the API for an endpoint changes, its payload or headers change, etc.: No need to wait for the plugin to be updated.

See the example of starting a conversation using `HylandKnowledgeDiscovery.Invoke` in the [JS Automation Examples](./README-Discovery-JS-Automation-Examples.md) file.

<br>

### `HylandKnowledgeDiscovery.startConversation`

A high level operation that starts a new conversation with a Knowledge Discovery agent. The answer is returned synchronously in the same response (no polling). The returned `conversationId` can then be used to ask follow-up questions that retain context from previous messages. Starting a new conversation per question is also the replacement for the deprecated single-shot `askQuestionAndGetAnswer`.

* Input: `void`
* Output: `Blob`, a JSON blob
* Parameters
  * `question`: String, required. The initial question to ask the agent.
  * `agentId`: String, optional. The ID of the agent to converse with. If not passed, the plugin uses the value of `nuxeo.hyland.cic.discovery.default.agentId`.
  * `contextObjectIdsJsonArrayStr`: String, optional (since 2025.25). A stringified JSON array of the ids of the documents the answer must be restricted to: the **Nuxeo document UUIDs**, as sent to CIC (not the `<source>__<uuid>` `documentId` returned in `documentReferences`: Knowledge Discovery finds nothing with it). Empty or not passed means no restriction.
  * `dynamicFilterJsonStr`: String, optional. A JSON object as string, containing a dynamic filter to narrow the search scope. The filter must match the agent's `dynamicFilterTemplate` configuration (see CIC Discovery documentation).
  * `extraHeadersJsonStr`: String, optional. A JSON object as string, with more headers than the one sent by the plugin, allowing for extra tuning if needed.
  * `configName`: String, optional. The name of the XML contribution to use for baseUrl, clientId, etc. If not passed, the plugin uses `"default"`.

> [!TIP]
> If you call the endpoint yourself with `HylandKnowledgeDiscovery.Invoke`, do not send `"contextObjectIds": null` (as some CIC examples do): Knowledge Discovery rejects it with a `400` ("The ContextObjectIds field is required"). Omit the field, or send an empty array.

The returned JSON is something like:

```
{
  "responseCode": 200,
  "responseMessage": "OK",
  "response": {
    "conversation": {
      "id": "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
      "lastModified": "2025-12-02T10:30:00Z"
    },
    "message": {
      "id": "f1e2d3c4-b5a6-7890-1234-567890abcdef",
      "answer": "Based on the documents, the main security policies are...",
      "documentReferences": [ ... ],
      "question": "What are the main security policies?",
      "feedback": null,
      "dateCreated": "2025-12-02T10:30:00Z",
      "dateAnswered": "2025-12-02T10:30:05Z",
      "agentVersion": 1,
      "status": "Answered"
    }
  }
}
```

See [JS Automation Examples](./README-Discovery-JS-Automation-Examples.md) for usage examples.

<br>

### `HylandKnowledgeDiscovery.continueConversation`

A high level operation that continues an existing conversation by sending a follow-up question. The agent uses previous messages in the conversation as context, enabling multi-turn dialogue. The answer is returned synchronously.

* Input: `void`
* Output: `Blob`, a JSON blob
* Parameters
  * `conversationId`: String, required. The ID of the conversation to continue, as returned by `HylandKnowledgeDiscovery.startConversation`.
  * `question`: String, required. The follow-up question to ask.
  * `agentId`: String, optional. The ID of the agent. If not passed, the plugin uses the value of `nuxeo.hyland.cic.discovery.default.agentId`.
  * `contextObjectIdsJsonArrayStr`: String, optional (since 2025.25). Same as for `startConversation`, applies to this message only.
  * `dynamicFilterJsonStr`: String, optional. A JSON object as string, containing a dynamic filter to narrow the search scope for this specific message.
  * `extraHeadersJsonStr`: String, optional. A JSON object as string, with more headers than the one sent by the plugin, allowing for extra tuning if needed.
  * `configName`: String, optional. The name of the XML contribution to use for baseUrl, clientId, etc. If not passed, the plugin uses `"default"`.

The returned JSON is something like:

```
{
  "responseCode": 200,
  "responseMessage": "OK",
  "response": {
    "id": "b2c3d4e5-f6a7-8901-2345-678901abcdef",
    "answer": "The project timeline is on track with an expected completion date of Q2 2026.",
    "documentReferences": [ ... ],
    "question": "Can you provide more details about the timeline?",
    "feedback": null,
    "dateCreated": "2025-12-02T10:35:00Z",
    "dateAnswered": "2025-12-02T10:35:03Z",
    "agentVersion": 1,
    "status": "Answered"
  }
}
```

See [JS Automation Examples](./README-Discovery-JS-Automation-Examples.md) for usage examples.

<br>

### `HylandKnowledgeDiscovery.conversationFeedback`

A high level operation that submits feedback on a specific message in a conversation.

* Input: `void`
* Output: `Blob`, a JSON blob
* Parameters
  * `conversationId`: String, required. The ID of the conversation containing the message.
  * `messageId`: String, required. The ID of the message to provide feedback on.
  * `feedback`: String, required. The feedback value. Must be one of: `"Good"`, `"Bad"`, or `"Retry"`.
  * `agentId`: String, optional. The ID of the agent. If not passed, the plugin uses the value of `nuxeo.hyland.cic.discovery.default.agentId`.
  * `extraHeadersJsonStr`: String, optional. A JSON object as string, with more headers than the one sent by the plugin, allowing for extra tuning if needed.
  * `configName`: String, optional. The name of the XML contribution to use for baseUrl, clientId, etc. If not passed, the plugin uses `"default"`.

See [JS Automation Examples](./README-Discovery-JS-Automation-Examples.md) for usage examples, including a full conversation flow (start, follow-up, feedback).

> [!TIP]
> For other conversation management operations (listing conversations, getting conversation details, retrieving message history, updating conversation metadata), you can use the low-level `HylandKnowledgeDiscovery.Invoke` operation with the appropriate HTTP method and endpoint. See the [CIC Conversations documentation](https://hyland.github.io/ContentIntelligence-Docs/tutorials/conversations) for the full list of endpoints.

<br>


## Support
**These features are not part of the Nuxeo Production platform.**

These solutions are provided for inspiration and we encourage customers to use them as code samples and learning
resources.

This is a moving project (no API maintenance, no deprecation process, etc.) If any of these solutions are found to be
useful for the Nuxeo Platform in general, they will be integrated directly into platform, not maintained here.

<br>

## License
[Apache License, Version 2.0](http://www.apache.org/licenses/LICENSE-2.0.html)

<br>

## About Nuxeo
Nuxeo Platform is an open source Content Services platform, written in Java. Data can be stored in both SQL & NoSQL
databases.

The development of the Nuxeo Platform is mostly done by Nuxeo employees with an open development model.

The source code, documentation, roadmap, issue tracker, testing, benchmarks are all public.

Typically, Nuxeo users build different types of information management solutions
for [document management](https://www.nuxeo.com/solutions/document-management/), [case management](https://www.nuxeo.com/solutions/case-management/),
and [digital asset management](https://www.nuxeo.com/solutions/dam-digital-asset-management/), use cases. It uses
schema-flexible metadata & content models that allows content to be repurposed to fulfill future use cases.

More information is available at [www.nuxeo.com](https://www.nuxeo.com).
