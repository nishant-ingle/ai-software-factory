# E8 — Pre-flight check

## Epic outcome

Before test authoring, workspace creation, or code generation starts, verify that the complete confirmed request can be delivered by the factory's current generators, templates, configured services, and local runtime. The check may create an in-memory validated candidate plan to map requirements, but it does not publish the plan or create project files before the gate passes. Proceed only when every requested capability has an evidence-backed implementation and verification path. If any requirement is unsupported, the evidence is incomplete, or a required service/tool is unavailable, stop before generation and explain the blocker to the user.

E8 is a gate after E1 confirmation and run creation, but before E2B planning. Its epic number follows the existing E7 reset-controls epic; at runtime, E2A invokes it as the first generation stage.

## Epic completion acceptance criterion

For every confirmed requirements snapshot, the factory produces a persisted, inspectable pre-flight decision before test authoring, workspace creation, or implementation. `READY` is possible only when every confirmed acceptance criterion maps to a capability the current factory can generate and a check that can verify it, and every required local tool, model provider, service, or configuration is available. Any unsupported or uncertain capability or missing prerequisite produces a blocked decision, a plain-language explanation with evidence, and no generated-project workspace or downstream stage execution. A blocked request does not alter its immutable confirmed snapshot; the user may revise it and explicitly confirm a new version. If a READY run later fails, the pre-flight mapping and failing criterion are retained for gap analysis; genuine capability gaps add a regression case, while implementation defects do not automatically blacklist a supported capability. `READY` means the request has a verified delivery path; it is not a guarantee that the generated app is bug-free. After all E8 stories pass, create `journey.md` in this directory according to the [shared journey specification](../README.md#journeymd-specification). Do not create the journey file before E8 is complete.

### E8-S1 — Define the verified capability catalog

**Story:** As the factory, I can compare a request with an explicit inventory of what the current generator and runtime can actually deliver.

**Prerequisites:** E2B-S1, E3B workspace/backend/frontend generation, and E4 quality checks. **Features:** Versioned capability catalog; requirement kinds; supported implementation patterns; supported field and interaction types; external-service and runtime prerequisites; verification evidence for each capability. **Steps:** Inventory the current templates, deterministic scaffolds, agents' allowed outputs, quality checks, and local runtime → record supported capabilities and their evidence → record hard limits and required configuration → validate the catalog against the actual code and checks → publish a catalog version for each assessment.

**Acceptance criteria:** Every listed capability names the generator/template path that implements it, the required runtime/configuration (if any), and the automated or explicitly manual check that can verify it; the catalog reflects current implemented patterns such as CRUD, read-only collection selectors, and the supported local Three.js figure selector; unsupported areas already known to the factory (for example scheduled jobs, audio playback, file upload, remote deployment, or unconfigured external integrations) are listed as unsupported unless a verified implementation path has since been added; optional or model-authored behavior is not presented as supported without an executable implementation and verification path; changes to templates or quality checks that affect capability coverage require a corresponding catalog update; catalog versions and their evidence are persisted with assessments; secret values are never stored in the catalog or report.

**Unit/integration tests:** Catalog schema and versioning; every supported capability resolves to existing generator and test evidence; unsupported capabilities remain blocked; stale/missing evidence cannot certify a capability; catalog updates do not silently change past assessments.

**UI/UX:** The catalog is internal implementation evidence. Show users concise capability names and explanations, not class names, model prompts, or internal file paths.

### E8-S2 — Assess the full confirmed request and current environment

**Story:** As a user, I learn whether the whole app I described is deliverable with this factory setup before it starts generating code.

**Prerequisites:** E1-S4 and E8-S1. **Features:** Snapshot-bound assessment; requirement-by-requirement capability mapping; safe environment checks; fail-closed verdict; structured pre-flight report and validated candidate plan. **Steps:** Read the exact immutable confirmed snapshot and capability catalog → produce and validate an in-memory candidate plan → decompose each feature, screen, constraint, and acceptance criterion into deliverable obligations → map each obligation to verified capability and test evidence → check only the environment prerequisites required by those mappings → aggregate findings → persist the report and candidate plan with snapshot and catalog versions.

**Acceptance criteria:** The report identifies the run, exact confirmed snapshot version, catalog version, decision, and timestamp; every confirmed requirement has a finding with its source requirement ID, verdict, capability/evidence mapping, and explanation; `READY` requires complete coverage with no unsupported, ambiguous, or unverified requirement; uncertain model interpretation is not sufficient evidence to pass; a model may suggest mappings or user-facing explanations but cannot overrule catalog evidence or upgrade an unknown/unsupported finding to ready; required provider/model configuration, local toolchain, and dependent services are checked when the app needs them; checks never expose API keys, tokens, or other secret values; missing configuration and unsupported product capabilities are distinguished in the report; assessment never edits the confirmed snapshot or silently removes, weakens, or substitutes a requested feature.

**Unit/integration tests:** Complete supported request passes with traceable evidence; one unsupported feature blocks an otherwise supported app; unknown/ambiguous requirements fail closed; missing provider/tool/service blocks only when required; secret redaction; snapshot version mismatch; model-suggested but unverified capability cannot pass; every requirement ID appears exactly once or has an explicit multi-part mapping.

**UI/UX:** Keep the check understandable as a short “Can we build this?” review. The detailed findings remain available for inspection without dumping raw logs or secrets.

### E8-S3 — Gate Temporal before planning and project setup

**Story:** As the factory, I start planning and generation only after pre-flight has approved the complete request.

**Prerequisites:** E2A-S1/S2, E2B-S1, E8-S2. **Features:** Ordered `PREFLIGHT` workflow stage before the public `PLAN` stage; persisted terminal not-deliverable outcome; no-workspace guarantee on a blocked request; retryable infrastructure errors kept distinct from a capability rejection. **Steps:** Add the pre-flight activity and stage contract → execute it immediately after the run starts → on `READY`, pass the exact validated candidate plan to `PLAN` for artifact materialization, then continue downstream → on a blocked verdict, persist the report and terminal run outcome → ensure no later activity or workspace creation can run → classify transient evaluator/service failures separately and use bounded activity retries.

**Acceptance criteria:** Temporal history shows `PREFLIGHT` before `PLAN`; `PLAN`, `TEST_AUTHORING`, `WORKSPACE_SETUP`, `BACKEND`, `FRONTEND`, and `QUALITY` are never scheduled unless pre-flight returns `READY`; a green decision passes the same validated plan to `PLAN` without a second model call or plan drift; blocked requests end in a distinct `NOT_DELIVERABLE` outcome with a persisted report and do not create an `output-projects/<run-id>` directory or partial project; retries of transient service failures are bounded and are not mislabeled as unsupported user requirements; replay is deterministic and does not repeat external probes or model calls outside activities; a retry/restart cannot let a blocked run continue; passed runs retain the exact approved snapshot/report versions for downstream stages; post-green build/test failures retain the requirement-to-capability mapping and failing criterion for E8-S5 gap analysis.

**Unit/integration tests:** Workflow ordering; READY proceeds to PLAN; blocked verdict stops before any downstream activity; absence of project workspace on block; transient activity failure retries then resumes; retry exhaustion returns a distinct setup failure; Temporal replay; duplicate start and worker restart preserve the same report and gate decision.

**UI/UX:** A blocked run is terminal and clearly different from a build failure. Do not label an unsupported request as a code-generation failure.

### E8-S4 — Explain the decision and support a deliberate revision

**Story:** As a user, I get a direct explanation when the factory cannot deliver my app yet, and can decide whether to revise the request.

**Prerequisites:** E5 run dashboard and E8-S3. **Features:** Pre-flight progress/result in the run view; readable blocker list; clear “not deliverable yet” language; revision path that preserves the confirmed snapshot. **Steps:** Expose pre-flight state and report through the run API → render the result before planning stages → show all blocking requirements with plain-language reason and evidence → offer the existing revision flow as an optional next action → require review and explicit confirmation of any revised snapshot.

**Acceptance criteria:** While assessment runs, the user sees a pre-flight state rather than a misleading planning/build status; on rejection, the UI says the app cannot be built with the current setup yet, lists each unsupported requirement or missing prerequisite and its reason, and confirms that generation stopped; no downloadable project or success state is shown; the original confirmed snapshot remains unchanged; a revision creates a new draft/version and cannot resume the rejected run automatically; on approval, the UI shows that the check passed and then the normal stages begin; accessibility roles announce stage and decision changes.

**Unit/UI tests:** Ready report progresses into planning; blocked report shows all blockers and no generated-project link; environment issue wording differs from unsupported capability wording; revision is a separate draft and requires explicit confirmation; report loading/error state; keyboard and screen-reader status announcements.

**UI/UX:** Use direct, calm language such as “Sorry, we can’t build this app with the current setup yet.” Follow it with concrete blockers and, where possible, a safe configuration or requirement revision that could make a later attempt deliverable. Never silently drop requirements or imply that a partial app satisfies the request.

### E8-S5 — Calibrate the gate from post-green failures

**Story:** As the factory maintainer, I can distinguish a pre-flight capability gap from an implementation defect when a request passed the gate but a later build failed.

**Prerequisites:** E8-S1–S4 and E4 quality reports. **Features:** Retained requirement-to-capability evidence; failure classification; regression prompts at multiple complexity levels; capability-catalog updates for confirmed gaps. **Steps:** Join a failed criterion to its confirmed requirement and pre-flight mapping → determine whether the capability itself was unsupported, the implementation failed within a supported capability, or evidence is inconclusive → for a confirmed capability gap, add a negative readiness fixture and update the catalog/rules → for a code defect, add a generation/quality regression without withdrawing the capability → for uncertainty, fail closed for the narrow affected pattern until verified.

**Acceptance criteria:** Every post-green failed run retains the pre-flight report, exact snapshot version, failed stage/criterion, and quality evidence; a repeatable capability gap becomes a regression scenario that must be blocked before workspace creation until a verified implementation path is added; an implementation defect within a supported capability is fixed and covered by a build/test regression without blanket-rejecting requests by word count or perceived complexity; uncertain attribution blocks only the smallest evidenced capability pattern and is visible as needing review; fixture suite includes simple supported, complex supported, and very complex unsupported requests; each supported case proceeds through real generated-project quality checks and its primary generated-app browser journey, while unsupported cases prove no downstream stage or output project ran.

**Unit/integration/E2E tests:** Re-run the exact confirmed request after classifying a failure; same capability gap remains blocked; code-defect regression still passes pre-flight and reaches implementation after its fix; simple and complex supported prompts pass and build; very complex prompt with unsupported requirements is rejected with all blockers and zero generated project.

**UI/UX:** The pre-flight result explains capability readiness in terms of user requirements. Complexity alone is never shown as the reason for rejection.
