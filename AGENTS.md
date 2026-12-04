# AGENTS.md

Nuxeo LTS 2025 plugin connecting the Nuxeo Platform to the Hyland Content Intelligence (CIC) cloud APIs: Knowledge
Enrichment (KE), Data Curation (DC), Knowledge Discovery (KD), Agents, Ingest, Content Lake.

Apply the global Nuxeo plugin rules from `~/.config/opencode/AGENTS.md`. This file is **committed to a public repo**
(deliberately NOT in `.gitignore`): no secrets, no PII, no local paths.

## Layout

- `nuxeo-labs-content-intelligence-connector-core/`: all Java, `OSGI-INF/` contribs, Web UI assets and tests.
- `nuxeo-labs-content-intelligence-connector-package/`: builds the marketplace zip
  `target/nuxeo-labs-content-intelligence-connector-<version>.zip` (no `-package` in the file name).
- Java root package `org.nuxeo.labs.hyland.content.intelligence`. The six families (`enrichment`, `datacuration`,
  `discovery`, `agents`, `ingest`, `contentlake`) mirror each other in `service/<family>/` and
  `OSGI-INF/service-<family>-contrib.xml`, with these exceptions:
  - no `AuthenticationTokenDataCuration`: DC reuses `AuthenticationTokenEnrichment`;
  - no `automation/datacuration/`: the DC op `HylandKECurateOp` lives in `automation/enrichment/`;
  - extra packages: `automation/ui/` (`CICGetUIBundleConfigOp`), `listener/`, plus the top-level
    `automation/HylandCIGetContributionNamesOp`.
- Shared plumbing: `service/AbstractCICServiceComponent`, `service/AbstractServiceDescriptor`,
  `service/CICServiceConstants`, `service/ServicesUtils`, `http/ServiceCall`, `http/ServiceCallResult`.
- `META-INF/MANIFEST.MF`: every `OSGI-INF/*.xml` goes in the single `Nuxeo-Component:` header, EXCEPT
  `deployment-fragment.xml` (auto-detected, must not be listed). Not defects, do not "fix": `Bundle-Version: 1.0.0`
  never tracks Maven, and `Bundle-SymbolicName` is still `nuxeo-hyland-content-intelligence-connector-core` (every test
  `@Deploy` and any third-party `Nuxeo-Require` use that name).
- Web UI, under `core/src/main/resources/web/nuxeo.war/ui/`:
  - `nuxeo-labs-content-intelligence-connector/nuxeo-labs-content-intelligence-connector-bundle.html` declares ALL the
    `<nuxeo-slot-content>`; `elements/` (Polymer) and `forms/` (reusable per-schema view/edit snippets) sit next to it.
  - Per-doctype layouts MUST be at `document/<doctype>/nuxeo-<doctype>-<mode>-layout.html` (the path Web UI resolves),
    never under the bundle folder.
  - i18n: `i18n/messages.json`, `messages-fr.json`, `messages-fr-FR.json`.

## Build, test, release

```bash
mvn clean install -DskipTests      # from the root: ALWAYS the full reactor after a Java change
mvn -pl nuxeo-labs-content-intelligence-connector-core test
mvn -pl nuxeo-labs-content-intelligence-connector-core test -Dtest=TestHylandKEEnrichOp
# offline run, every CIC_* variable unset:
env $(env | grep ^CIC_ | cut -d= -f1 | sed 's/^/-u /') mvn -pl nuxeo-labs-content-intelligence-connector-core test
```

- Never build only `-pl ...-core` before deploying: the package module would ship the stale JAR.
- No CI, no formatter, no checkstyle, no `.editorconfig`: the local root build is the only gate.
- Releases are manual and untagged: a `Post 2025.X.0 release` commit bumps the three poms by one minor. Never bump
  the poms unless asked.
- `@since 2025.N` on new public API, N being the minor of the root pom `-SNAPSHOT` version (= the next release). The
  `@since 2025.16 (note: not properly tracked, ...)` placeholders: correct them only when the real version is known.

### Live tests (`test/ConfigCheckerFeature`)

Most tests call the live CIC APIs. `ConfigCheckerFeature` copies `CIC_*` env vars into the `nuxeo.hyland.cic.*` system
properties, and its `has*ClientInfo()` gates silently skip a family whose vars are missing. Trust its code, not its
Javadoc (which lists `CIC_AGENTS_CLIENT_ID` and a `CIC_CONTENTLAKE_SOURCE_ID` that are never read).

| Family | Vars ANDed into the gate (all also need `CIC_AUTH_BASE_URL`) |
|---|---|
| Enrichment | `CIC_ENRICHMENT_BASE_URL`, `CIC_ENRICHMENT_CLIENT_ID`, `CIC_ENRICHMENT_CLIENT_SECRET` |
| Data Curation | `CIC_DATA_CURATION_BASE_URL`, `CIC_DATA_CURATION_CLIENT_ID`, `CIC_DATA_CURATION_CLIENT_SECRET` |
| Discovery | `CIC_DISCOVERY_CLIENT_ID`, `CIC_DISCOVERY_CLIENT_SECRET`, `CIC_DISCOVERY_ENVIRONMENT` |
| Agents | **`CIC_DISCOVERY_CLIENT_ID`, `CIC_DISCOVERY_CLIENT_SECRET`** (not `CIC_AGENTS_*`) |
| Ingest | `CIC_INGEST_CLIENT_ID`, `CIC_INGEST_CLIENT_SECRET`, `CIC_INGEST_ENVIRONMENT` |
| Content Lake | `CIC_CONTENTLAKE_CLIENT_ID`, `CIC_CONTENTLAKE_CLIENT_SECRET`, `CIC_CONTENTLAKE_ENVIRONMENT` |

- For KD, Agents, Ingest and Content Lake the `*_BASE_URL` var is copied but not gated: a missing one fails at call
  time instead of skipping. The Ingest branch logs a copy/pasted "Content Lake" message: read the var names.
- 4 of the 5 `TestHylandAgentOperations` tests gate on `hasDiscoveryClientInfo()`, so they also need
  `CIC_DISCOVERY_ENVIRONMENT`.
- Test fixtures (`CIC_DISCOVERY_UNIT_TEST_AGENT_ID`, `CIC_AGENT_FOR_UNIT_TEST`, `CIC_AGENT_KD_RAG_UNIT_TEST_AGENT_ID`,
  `CIC_INGEST_UNIT_TEST_REPO_SOURCE`, `CIC_CONTENTLAKE_UNIT_TEST_REPO_SOURCE`) are not part of the gates: always read
  them with `ConfigCheckerFeature.getFixtureOrSkip(...)` after the `has*ClientInfo()` check, never a raw
  `System.getenv` (it failed with a null id, or silently returned and passed). `CIC_DISCOVERY_UNIT_TEST_REPO_SOURCE`
  is declared but unused.
- Surefire runs all classes in one JVM and an already-set system property counts as present, so a full `mvn test`
  with the vars exported runs every live family: slow, and it consumes CIC quota.
- **Green does not mean CIC was exercised.** Fully offline classes: `TestAutomationRegistration`,
  `TestCICEnrichmentEvent`, `TestCICEnrichmentEventIsolation`, `TestCICEnrichmentHelper`, `TestCICEnrichmentOpParams`,
  `TestCICEnrichmentWorkSession`, `TestCICGetUIBundleConfigOp`, `TestKDConversationOffline`, `TestMiscAutomation`,
  `TestMoreLogsTraces`, `TestPartialConfigOverride`, `TestServiceCallResult`, `TestServicesUtils`,
  `TestXMLContributions`. The other classes are live-gated, apart from trivial `testServiceIsDeployed`-style methods.
  No live test runs a `CIC.*` op on a real blob. The whole suite must stay green with no `CIC_*` var set.
- KD `contextObjectIds` restriction tests (`TestHylandKDService.shouldRestrictConversationToContextObjectIds`,
  `TestHylandKDOperations.shouldAskQuestionForUIRestrictedToInputDocuments`) `Assume`-skip, after a WARN, when the
  unrestricted question references no document (nothing to restrict to). The older conversation tests still pass
  WITHOUT asserting anything on a non-200.
- `TestAutomationRegistration` classpath-scans the compiled `automation` package for `@Operation` classes (ID
  uniqueness + each ID resolves to its class + single category). Keep the scan, never a hardcoded list: it is what
  catches an unregistered, duplicate-ID or mis-categorized op.
- `TestXMLContributions.classificationVocabulariesShouldBeUsable` needs the test-only
  `test-vocabulary-template-contrib.xml`, because `nuxeo-platform-default-config` (which declares `template-vocabulary`)
  is not on the test classpath.
- `RollbackThrowingKEDoneListener` (+ `test-ke-done-throwing-listener-contrib.xml`) is a test-only fixture of
  `TestCICEnrichmentEventIsolation`.

## Configuration and services

- **Never guess a `nuxeo.hyland.cic.*` param name: copy it from the contrib XML or the `*_PARAM` constant.** Renaming
  any of them breaks existing `nuxeo.conf` files. Known traps:
  - KE mixes `nuxeo.hyland.cic.contextEnrichment.baseUrl` with `nuxeo.hyland.cic.enrichment.clientId`/`.clientSecret`;
  - DC mixes `nuxeo.hyland.cic.dataCuration.baseUrl`/`.auth.*` with `nuxeo.hyland.cic.datacuration.clientId`/`.clientSecret`;
  - `nuxeo.hyland.cic.pullResultsMaxTries`/`.pullResultsSleepInterval` look global but are KE-only (DC has its own
    `datacuration.` variants; KD has none since 2025.25), as is `nuxeo.hyland.cic.enrichment.batchSize`;
  - Java-only params (absent from the XML): `pullResults*`, `*.default.sourceId`, `discovery.default.agentId`,
    `enrichment.batchSize`.
- Truly plugin-wide params: `nuxeo.hyland.cic.moreLogs`, `nuxeo.hyland.cic.http.connectTimeout` (30 s) and
  `.readTimeout` (120 s, `0` = forever, applied in `ServiceCall.openConnection`). Booleans go through
  `ServicesUtils.configParamToBoolean` (`true/yes/on/1`, `false/no/off/0`).
- Each extension point holds several named contributions, selected by the ops' `configName` param (default
  `"default"`). Unknown names must fail fast via `AbstractCICServiceComponent.getDescriptorOrThrow` (KE:
  `getKEDescriptorOrThrow`, used by the embeddings ops before their "not configured" skip); only the KE
  `getEmbeddings*`/`getPictureRenditionName` accessors keep the nullable `getDescriptor` on purpose.
- **Same-name contributions MERGE** (`registerDescriptorExtension` → `existing.merge(...)`): only non-blank values
  win, and `merge()` resets the cached `authTokenParams`. Adding an `@XNode` field to a descriptor requires: getter,
  a `merge()` override chaining to `super` (else the field is lost on override), the XML declaration (with a
  `${nuxeo.hyland.cic.*}` param when deployment-specific), and the README "Overriding an *existing* contribution"
  example, since users keep a full copy of `default`. Covered offline by `TestPartialConfigOverride`.
- A blank `tokenGrantType`/`tokenScope` cannot come from the plugin's XML (non-empty defaults): it means another
  contribution replaced the descriptor.
- Environment: `AuthenticationToken.requiresEnvironment()` (DISCOVERY, INGEST, CONTENTLAKE) must agree with the
  descriptors' `requiresEnvironment()`; `requiresEnvironmentHeader()` is deliberately narrower (DISCOVERY, INGEST):
  Content Lake uses the environment in its host name, never as the `hxp-environment` header.
- `AuthenticationToken.getToken()` is `synchronized` and calls `checkConfigOrThrow()`; `token`/`tokenExpiration` are
  only ever set or cleared together (`invalidate()`). One instance is shared by all threads via static maps.
- URLs: pass every caller- or upstream-supplied id through `ServicesUtils.encodePathSegment` (path) or
  `encodeQueryParam` (query), never raw concatenation.
- `ServiceCall` reads the error stream on non-2xx, so `ServiceCallResult` must tolerate non-JSON bodies
  (`parseResponseOrRaw`).
- **KE is v2-only.** Do not reintroduce a v1 path or a v1/v2 switch. Actions use v2 lowerCamelCase names
  (`imageDescription`), tests included. The `instructionsV2JsonStr` param names stay (Studio chains use them).
- **KD is Conversation-API-only.** KD deprecated the single-shot flow (`POST /agent/agents/{id}/questions` + polling
  `GET /qna/questions/{id}/answer`); its service methods and `discovery.pullResults*` params were removed in 2025.25.
  Do not reintroduce them: one new conversation per question is the replacement. `contextObjectIds` (start AND
  continue) takes the raw Nuxeo UUIDs: KD finds nothing with its own `<source>__<uuid>` `documentId`, and rejects
  `"contextObjectIds": null` with a 400, so `HylandKDServiceImpl.buildConversationPayload` omits it when empty.
- KD `Hxp-App` header: `KDDescriptor.hxpApp` / `nuxeo.hyland.cic.discovery.hxpApp`, default `hxai-discovery`
  (`cin-ece-kd` + scope `hxp` for ECE-powered KD; both worked live on the presales account). Built by
  `HylandKDServiceImpl.buildHeaders`: blank falls back to the default (a pre-2025.25 copy of `default` has no
  `<hxpApp>`), and extra headers override case-insensitively. The plugin's Web UI never passes extra headers.
- `moreLogs` traces go through `ServicesUtils.logCICCall(...)` (the calls to CIC, wired for KE + `HylandKECurateOp`,
  logged as `DC`) or `logIfMoreLogs(...)` (polling steps, Work scheduling); both check the flag, so callers never
  guard them. Never a plain per-call `log.info`: `org.nuxeo` is at WARN in Nuxeo's default `log4j2.xml`, so it is
  invisible even with `moreLogs`, and floods the logs once someone raises the level. Verbose payload dumps must stay
  behind `isMoreLogs()`, never `log.isInfoEnabled()` (KD dumps end-user questions). `isMoreLogs()` is intentionally
  not cached (tests toggle it in the shared JVM).
- Long polling: use a `sleepBetweenPullAttempts()`-style helper (restore the interrupt flag, throw `NuxeoException`);
  public service methods and ops must not declare `throws InterruptedException`.

## Operations

- Every op returns a JSON `Blob` envelope `{responseCode, responseMessage, response, objectKeysMapping?}`; never alter
  the upstream `response` payload.
- Never rename an operation ID (Studio projects and the predecessor plugin depend on them). Every `@Operation` class
  must also be listed in `OSGI-INF/automation-contrib.xml`.
- Every `@Operation` uses `category = CICServiceConstants.OPERATION_CATEGORY` (`"CIC (Labs)"`), never a literal:
  enforced by `TestAutomationRegistration.everyOperationShouldUseThePluginCategory`.
- UI-only ops have look-alike names, do not confuse them: `HylandKD.AvailableAgents` lists local `CICAgentAndConfig`
  docs (user session, READ ACLs) while `HylandKnowledgeDiscovery.getAllAgents` calls CIC; likewise
  `HylandAgents.AvailableAgenticAgents` vs `HylandAgents.getAllAgents` / `CIC.GetAllAgents`.
- `CIC.KDAskQuestionForUI` (the `cic-kd-ask-question-with-selected` button) starts one KD conversation per question
  with its input docs as `contextObjectIds`, and must keep validating KD-returned ids (canonical `UUID.fromString`
  round trip, `extractReferencedDocIds`) before building its NXQL.
- `HylandKnowledgeDiscovery.askQuestionAndGetAnswer` is a deprecation stub (`deprecatedSince = "2025.25"`): it keeps
  its ID and params (all optional) and returns `responseCode` 410 with a migration message, never calling CIC. Do not
  reconnect it.

### KE document ops (`automation/enrichment/CIC*Op`, base `AbstractCICEnrichmentOp`)

- The 10 `CIC.*` document ops accept a document or a `DocumentModelList` (processed in batches: `batchSize` param,
  `<= 0` → `nuxeo.hyland.cic.enrichment.batchSize`, default 10) and `runAsynchronously`.
- Async contract (`CICEnrichmentWork`, category and dedicated queue `cicEnrichment`, `cic-workmanager-contrib.xml`,
  1 thread unless `nuxeo.works.queue.cicEnrichment.maxThreads`): the Work re-creates the op by reflection and restores
  its params with `applyAsyncParams(JSONObject)`.
  So every concrete op needs a public no-arg constructor, and **every new `@Param` must be written in the op's
  `buildParamsJson()` AND restored in `applyAsyncParams()` (chaining to `super`)**. `AbstractCICImageEnrichmentOp` /
  `AbstractCICTextEnrichmentOp` and `getActionName()` stay `public` for the same reason.
- `saveDocument` is a `Boolean` param on purpose: `null` (not passed) must not trigger the async "saveDocument=false"
  WARN, so `baseParamsJson` only writes it when set, and the sync paths pass `Boolean.TRUE.equals(saveDocument)`.
- The Work forces `saveDocument=true` and runs in the scheduling user's session (`openUserSession()`), falling back to
  a system session only when no user name was captured. Do not revert to `openSystemSession()`: it lets a READ-only
  user write. Test it through ACLs (`TestCICEnrichmentWorkSession`), not `dc:lastContributor` (identical both ways).
- Event `cicCallKEDone` (`CICEnrichmentEvents`): async only, one per CIC call/batch, status `SUCCESS`/`FAILURE`/
  `NO_CALL`. The Work commits the enriched docs BEFORE firing, so no listener can roll them back; keep the separate
  `isTransactionMarkedRollback()` branch (`isTransactionActive()` is false on a rollback-only tx).
- An unexpected exception must be reported as `FAILURE` (never the initial `SUCCESS`), then rethrown, on both paths:
  `processBatch` from its single `finally`, `runForDocument` via `reportUnexpectedSingleDocFailure` (+ `CICError`).
- Metadata-generation ops require `kSimilarMetadataJsonStr` (KE v2 rejects an empty example) and throw on blank;
  example values live only in the Web UI bundle, never as a Java default.
- `CICEnrichmentHelperImpl.metadataJsonValueToString`: keep `0`/`false` (only `null`/`""` are dropped), never coerce
  numbers to booleans, and the hyphen → `\u2022` substitution on `YYYY-MM-DD` values is deliberate.
- `listener/CICAgenticAgentLookupListener` (async post-commit `documentCreated`) auto-runs `CIC.AgenticAgentLookup` on
  new `CICAgenticAgentAndConfig` docs; a blank `agentId` is only logged.

## Hot reload

- A **partial** same-name override (Studio) survives a cold start (merge) but NOT a hot reload:
  `unregisterDescriptorExtension` removes the whole entry and the plugin's own contribution is not re-registered.
  Hence the README tells users to keep a FULL copy of `default`.
- `org.nuxeo.runtime.reload_strategy=restart` is not a workaround (it NPEs in Nuxeo's `ReloadComponent`); do not
  suggest it. Do not migrate to Nuxeo's `DescriptorRegistry` either (runtime-wide, cleared on any `deactivate()`).
- Reproduce offline with `mgr.unregister(new ComponentName("org.nuxeo.labs.hyland.content.intelligence.test.partialoverride"))`
  + `mgr.unstash()`; `HotDeployer` takes another path and does not reproduce it.

## Web UI

- Naming: doctypes `cic<name>` (no separator), schemas `cic_*`, directories/forms/elements `cic-*`, i18n keys
  `label.ui.cic.*`. The `label.ui.cic.kd-*` keys are kept as-is for Studio overrides: do not rename them.
- The three `messages*.json` must share the same key set, and `messages-fr.json` / `messages-fr-FR.json` stay
  byte-identical. Not orphans, do not delete: `label.document.type.cic*` (implicit doctype translation) and
  `label.cic.imageclass.*` / `label.cic.textclass.*` (used by `directories/cic-*.csv`).
- `elements/cic-ui-config-page.html` (admin page, `CIC.GetUIBundleConfig`): its regex parser only returns slot-contents
  named `cic-*` and only sees an explicit `label="label.ui.cic...."` attribute on the inner element, so every new
  `cic-*` slot-content must pass one. Its `_forms` catalog is hardcoded: update it (and the README "Reusable form
  elements" table) when adding or removing a `forms/cic-*.html`.
- Two agent pickers, do not mix them up: `cic-agent-and-config-picker` (native `<select>` on purpose, fed by
  `HylandKD.AvailableAgents`, used by the KD dialogs) and `cic-agent-selector` (dialog over `CIC.GetAllAgents`, used in
  the agent doctypes' create/edit layouts).
- KE buttons are stock `<nuxeo-operation-button>` with `runAsynchronously: true` and a `label.ui.cic.*.scheduled`
  notification.
- Polymer i18n: every element using `i18n(...)` declares `behaviors: [Nuxeo.LayoutBehavior]` (`this.i18n` is not a
  Polymer built-in). Label-like properties default to a plain i18n KEY rendered with `[[i18n(label)]]`; never
  pre-translate in a property default and never call `window.nuxeo.I18n.translate(...)` at definition time (frozen
  locale, or the whole `properties` block silently lost).
- Icon prefixes are iconset names: `icons:` only covers `iron-icons.js`; e.g. `forum`/`chat` are `communication:`. A
  wrong prefix renders an empty button with no error.

## Docs

- `README.md`: user-facing reference (config params, buttons, document model, multi-doc/async enrichment,
  `cicCallKEDone`). Update it with any user-visible change.
- `docs/low-level/`: the low-level (`HylandKnowledge*`, `HylandAgents.*`) operations and JS automation examples; links
  between these files are relative.
- Comparing with the Nuxeo platform, Web UI or the original Studio project needs sources outside this repo: ask the
  user where they are, do not guess a path or fetch them from the web.
