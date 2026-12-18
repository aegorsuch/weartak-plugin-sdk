# Local voice-command catalog V1

Package: `com.weartak.plugin.sdk.commands.v1`.

This optional host-owned interface supports local user-facing actions and read-only query
tools. It provides no recognition engine, language model, network transport, command
implementation, or medical-specific decision logic.

## Negotiation and compatibility

Publish the extension in the existing `PluginInitParcel.hostExtras`:

```kotlin
hostExtras.putInt(VoiceCommandContractV1.EXTRA_VERSION, VoiceCommandContractV1.VERSION)
hostExtras.putBinder(VoiceCommandContractV1.EXTRA_CONTROL, commandControl)
```

`commandControl` implements `IVoiceCommandHostV1.Stub`. Keys:

- Version: `com.weartak.plugin.commands.version` (integer `1`).
- Binder: `com.weartak.plugin.commands.v1`.

Consumers call `VoiceCommandContractV1.fromHostExtras(init.hostExtras)`. Null means
unsupported or incompatible, not an empty catalog. Require both the exact version and Binder.
This extension works through existing initialization paths; do not change `getApiVersion`,
V1/V2/V3 initialization signatures, existing AIDL transaction order, or existing parcel layouts.
Older hosts omit the extras; older plugins ignore them.

Use worker threads. Drop the Binder, cached pages, revisions and cursors on stop, unbind or
Binder death. Handle Binder failures explicitly; an interrupted invocation has an uncertain
outcome and must not be blindly repeated. The SDK helper does not catch Binder failures or
turn them into success-shaped defaults.

## Interface and models

```aidl
interface IVoiceCommandHostV1 {
    VoiceCommandCatalogV1 getCatalog(@nullable String cursor);
    VoiceCommandResultV1 invoke(in VoiceCommandRequestV1 request);
}
```

All models are Kotlin `@Parcelize` parcelables:

| Model | Fields, in wire order |
|---|---|
| `VoiceCommandV1` | `commandId: String`, `source: Int`, `sourcePluginId: String?`, `sourceLabel: String`, `label: String`, `arguments: List<VoiceCommandArgumentSpecV1>`, `confirmationRequired: Boolean`, `enabled: Boolean`, `readOnly: Boolean`, `outputs: List<VoiceCommandArgumentSpecV1>` |
| `VoiceCommandArgumentSpecV1` | `name: String`, `label: String`, `type: Int`, `required: Boolean` |
| `VoiceCommandArgumentV1` | `name: String`, `type: Int`, `stringValue: String?`, `booleanValue: Boolean?`, `longValue: Long?`, `doubleValue: Double?` |
| `VoiceCommandCatalogV1` | `code: Int`, `revision: String?`, `commands: List<VoiceCommandV1>`, `nextCursor: String?` |
| `VoiceCommandRequestV1` | `requestId: String`, `catalogRevision: String`, `commandId: String`, `arguments: List<VoiceCommandArgumentV1>` |
| `VoiceCommandResultV1` | `requestId: String`, `commandId: String`, `code: Int`, `message: String?`, `values: List<VoiceCommandArgumentV1>`, `provenance: List<VoiceCommandProvenanceV1>` |
| `VoiceCommandProvenanceV1` | `sourceId: String`, `label: String`, `revision: String` |

Collections default to empty, nullable values to null, and command flags to false except
`enabled`, which defaults to true. Required constructor fields remain explicit in source.
Names of input/output fields are unique within each schema. Unknown types/sources/codes fail
closed. `TYPE_STRING=1`, `TYPE_BOOLEAN=2`, `TYPE_LONG=3`, `TYPE_DOUBLE=4`; exactly one value field
must be non-null and match the type. Doubles must be finite. No string/numeric/Boolean coercion.
Optional inputs are omitted, not passed as null. Input/output argument names match
`[A-Za-z][A-Za-z0-9_.-]{0,63}`.

`SOURCE_BUILT_IN=1` requires null `sourcePluginId`; `SOURCE_PLUGIN=2` requires a nonblank
plugin identity. `sourceLabel` identifies the supplying host/plugin to the wearer.
Host assigns globally unique, opaque command IDs stable across restarts and localization;
do not use list position or label as identity and do not parse IDs to select a route.

## Discovery and deterministic selection

1. Call `getCatalog(null)` and validate the page with `VoiceCommandValidatorV1.validateCatalog`.
2. Keep the opaque `revision`; follow `nextCursor` until null, always requiring the same revision.
3. Reject duplicate IDs across pages, repeated cursors, or any error. Discard partial snapshots.
4. Present labels grouped/disambiguated by source. A missing command is unavailable, not an
   instruction to invent an action.
5. Match recognized text to a label only when exact normalized matching is unambiguous;
   otherwise show a picker. Collect required typed inputs in schema order, using each spec's
   label as its prompt. No model or broad fuzzy matching is assumed on Wear OS.
6. Validate the request against the selected command and revision before invoking.

First-page success may be empty; intermediate pages cannot be empty. Every page belongs to
one caller/binding-scoped snapshot. Host must invalidate the snapshot when commands, schemas,
confirmation policy or enabled state change. Unknown, malformed, expired or foreign cursors
return `STALE_CATALOG`, with no partial page. The host chooses cursor/revision lifetimes and
must bound retained snapshot resources; clients must handle expiry without invoking stale data.

Host should enumerate only explicitly approved user-facing built-in functions and currently
enabled plugins' actions. Hosted UI action schemas are not permission to expose every
internal method. Preserve fixed action arguments in the host's route registry, not in
caller-editable routing metadata. Recheck all user-facing/target policy on dispatch.

## Dispatch, confirmation and results

Create a fresh request ID for each explicit user invocation. Request ID and catalog revision
are opaque tokens matching `[A-Za-z0-9._:/-]{1,128}`. Result echoes request and command IDs.
Validate results with `validateResult(result, request, command)` to enforce output schema and
query provenance; the two-argument overload usage only checks structural/correlation rules.

| Code | Value | Meaning |
|---|---|---|
| `OK` | 0 | Local action/query completed; no claim of downstream delivery or domain safety |
| `ACCEPTED` | 1 | Dispatch accepted; completion/answer unavailable |
| `UNSUPPORTED` | 2 | Capability unsupported |
| `UNAUTHORIZED` | 3 | Caller not permitted |
| `INACTIVE` | 4 | Binding/session inactive |
| `INVALID_REQUEST` | 5 | Invalid inputs or request ID reused for different content |
| `NOT_FOUND` | 6 | Command not available |
| `DISABLED` | 7 | Command disabled |
| `STALE_CATALOG` | 8 | Snapshot/revision/cursor no longer valid |
| `CONFIRMATION_REQUIRED` | 9 | No command dispatched; awaiting host-owned confirmation |
| `BUSY` | 10 | Refused before dispatch, including exhausted retention capacity |
| `FAILED` | 11 | Failed before any side effect |
| `OUTCOME_UNKNOWN` | 12 | Side effects may have occurred; do not retry automatically |

Catalog allows only `OK`, `UNSUPPORTED`, `UNAUTHORIZED`, `INACTIVE`, `STALE_CATALOG`, `BUSY`,
and `FAILED`. Non-OK catalogs have null revision/cursor and no commands. Only OK invocation
results may contain typed outputs/provenance; required output specs apply only to OK.
Messages are optional user-facing detail, never a substitute for the status code or typed values.

Before any effect, host authenticates the real Binder caller against the live enabled binding,
checks the selected target's current identity/state/authorization, validates revision and exact
arguments, and checks confirmation requirements. Caller-supplied flags, tokens, arguments, or
metadata cannot bypass confirmation. For a valid confirmation-required invocation, host owns
confirmation initiation: it may retain the immutable request and present host UI/notification,
but returns CONFIRMATION_REQUIRED without dispatch. Only approval in host-owned UI may execute
the retained command, after rechecking authorization, revision, target state and all arguments.
If host cannot surface UI safely, it must not dispatch. Plugin can report awaiting host
confirmation; this interface has no completion callback, confirmation token, or resume method.
`validateInvocation` reports `confirmation_required` only after other input/state checks pass;
that error permits host-owned review staging, never direct execution. No generic arbitrary
intent, shell, or privileged route.

Host retains immutable request/result records for the binding lifetime, serializes duplicate
dispatches, returns the recorded result for identical retries, and rejects request-ID reuse with
different content. When retention capacity is exhausted, reject new requests before dispatch.
An uncertain recorded dispatch remains uncertain and is never executed again. Revocation/teardown
invalidates records and all access; clients must not replay old requests into a new binding.
An identical confirmation-request replay must not create another prompt or another execution;
the original CONFIRMATION_REQUIRED response remains the plugin's observation even after host
UI completes. Host must cancel pending review on teardown and reject expired/stale approvals.
These are host implementation obligations, not guarantees implemented by this contract library.

Legacy plugin `invokeMainUiAction` is void: return ACCEPTED after successful local dispatch,
not OK or a fabricated query answer. Its existing action-argument contract is string-only;
advertise string inputs and preserve that wire behavior. Typed query providers need an explicit
host adapter/provider; this SDK extension does not add plugin-side query registration or execution.

For `readOnly` tools, host guarantees no command side effects and grounds OK results in
verified local data. Return typed values matching `outputs` and at least one provenance reference
identifying the local source and its revision. References are metadata, not proof: host must
verify source validity, freshness and authorization; SDK only validates shape. Do not infer safety
judgments from OK, synthesize unsupported answers, or expose secrets in labels, messages or logs.

## Bounds and validation

`VoiceCommandValidatorV1` returns existing `ContractValidationResult<T>` with explicit issue
codes. It never silently truncates IDs/values or coerces types. Host must use validation before
dispatch and convert failures into explicit protocol results; validation is not authorization.

Limits: 32 commands/page; 16 input/output specs/values per list; 8 provenance references;
256 UTF-8 bytes per ID/label; 128 per request ID/revision/cursor; 1024 per string value;
512 per result message. Strings must be well-formed UTF-8 and free of control characters;
only string values may be empty. Each serialized page, request and result must fit 64 KiB
before Binder framing. Paginate earlier when necessary; count caps alone do not ensure fit.
Validate each page and aggregate IDs/revisions/cursors on the client; do not publish partial data.
Existing consumer rules retain the new Binder and parcelable classes in minified consumers.
