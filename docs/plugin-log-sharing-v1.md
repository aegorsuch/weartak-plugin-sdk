# Plugin log sharing V1

This optional host-owned handoff lets a plugin offer its own UTF-8 logs to the existing
WearTAK contact-sharing workflow. The SDK supplies wire shapes and structural validation,
not the host picker, privacy warning, log storage, transport or acknowledgement.

## Negotiation

Package: `com.weartak.plugin.sdk.logshare.v1`. The host puts both entries in the existing
`PluginInitParcel.hostExtras`:

```kotlin
extras.putInt(LogShareContractV1.EXTRA_VERSION, LogShareContractV1.VERSION)
extras.putBinder(LogShareContractV1.EXTRA_CONTROL, logShareControl)
```

Keys are `com.weartak.plugin.logshare.version` (integer `1`) and
`com.weartak.plugin.logshare.v1` (host Binder). A plugin calls
`LogShareContractV1.fromHostExtras(init.hostExtras)`; null means unsupported. Missing support
must be surfaced, not silently redirected to another channel. Existing V1/V2/V3 wires and
initialization layouts remain unchanged. No discovery call sends data or opens UI.

```aidl
interface IPluginLogShareHostV1 {
    int stage(in LogShareRequestV1 request, in ParcelFileDescriptor payload);
    LogShareStatusV1 getStatus(String requestId);
    LogShareReviewV1 getReview(String requestId);
    int cancel(String requestId);
}
```

Wire fields:

| Model | Fields in order |
|---|---|
| `LogShareRequestV1` | `requestId: String`, `payloadLengthBytes: Long` |
| `LogShareStatusV1` | `requestId: String`, `code: Int`, `state: Int = 0` |
| `LogShareReviewV1` | `requestId: String`, `code: Int`, `reviewIntent: PendingIntent? = null`, `expiresAtElapsedRealtimeMillis: Long = 0` |

`requestId` matches `[A-Za-z0-9._:/-]{1,128}` and must be fresh per user-requested send.
Only strict UTF-8 plaintext logs of **1..1,048,576 bytes** are accepted, via read-only
regular-file `ParcelFileDescriptor`. Caller supplies no path, URI, recipient, contact,
filename, ZIP, caller Intent or arbitrary mission-package metadata. Use a private, stable
snapshot; do not mutate it while the host may still be copying it. The caller may close its
own descriptor after `stage` returns; host duplicates it before returning ACCEPTED. The host
closes every host-owned descriptor on all paths. Host may enforce lower operational limits.

## Host lifecycle and security

The host authenticates the actual Binder UID against the current enabled plugin binding on
**every** call. Bind IDs, state, pending capability and retained bytes to that binding and
invalidate them on unbind, stop, process death or expiry. Binder possession/request ID is
not authorization. Enforce per-binding capacity and retained-ID limits before admitting work;
do not leak whether another binding owns an ID. Records prevent repeated IDs from staging or
sending again for the binding lifetime, including failed/cancelled IDs. A repeated `stage`
returns `REPLAYED_REQUEST`; query status for the original ID. Never auto-retry a lost or
uncertain stage/send result, or generate a new ID without a new explicit wearer action.

`stage` duplicates the incoming descriptor and reserves the request synchronously; it does not
read the payload, launch UI or perform network work on Binder/UI threads. ACCEPTED means
**queued for staging only**. Before copying, check actual regular-file type, read-only access
mode and a valid request; perform bounded, cancellable background I/O with a deadline. Verify
actual bytes, exact declared length, EOF and strict UTF-8; reject oversize/changed/invalid or
unavailable input. Caller-owned bytes may change: stage and validate a private snapshot, and
make the host review/send use that same snapshot. No caller path/filename is trusted.

Keep logs private and short-lived. Cleanup stage data and host descriptor on cancellation,
rejection, expiry, failure and binding teardown, and after completed transfer when no longer
needed. Guard concurrency, free-space and time/resource budgets. Do not write contents,
recipient/contact identifiers or review capabilities into ordinary logs or status parcels.
An interrupted/failed transfer may already have uploaded data: cleanup does not undo disclosure.

`getReview` first issues a capability only in READY after staging succeeds. Host issues a single immutable,
one-shot, explicit private host Activity PendingIntent, unique to binding and request (Intent
extras alone are not PendingIntent identity). It carries no caller-supplied target/details.
Repeated lookups for an already issued, unconsumed capability return the same capability and
original expiry even if review is pending; no remint/reset.
Host cancels it on teardown, expiry, cancellation and consumption; reject replay. Review
expires within **300,000 ms of stage admission**, measured by `SystemClock.elapsedRealtime()`.
Staging must also finish within that deadline. Once a transfer starts, use the transport's
own acknowledgement deadline rather than treating stage expiry as proof of cancellation.

Wearer must initiate sharing explicitly from foreground plugin UI. The host cannot prove
foreground from a Binder call: enforce Android launch restrictions and fail closed if safe
review cannot be shown. Caller validates the review and explicitly launches its IntentSender
from the foreground Activity, with null fill-in and no flag overrides. No background launch,
notification fallback, automatic send or silent recipient choice. Review success returns an
immutable one-shot private Activity PendingIntent; error returns no capability and zero expiry.
Client verification checks authenticated creator package/UID, activity type, immutability,
matching ID and deadline; it cannot inspect one-shot creation or guarantee actual caller
foreground. API 31+ is required for verification; an older host must report unsupported.

PendingIntent is a bearer capability, not proof of launching UID. The host rechecks live
binding, pending state and expiry on review entry and at consent. It must atomically consume
consent before transfer and reject duplicate/replayed/stale capability use. Opening or closing
UI or receiving an Activity result is not consent or evidence of delivery.

Host owns a privacy warning that logs may contain sensitive information, plus a clear warning
that local Wi-Fi transfer uses **unencrypted HTTP**. Host owns destination selection (connected
server or available local Wi-Fi), fresh non-self contact selection with a chat endpoint, and
explicit wearer approval. It rechecks transport/session and selected recipient immediately
before transferring. Host packages only the approved snapshot as its own Mission Package ZIP,
enforcing the existing **8 MiB total archive limit** including overhead. Server transfer uses
authenticated HTTPS; local transfer uses the existing plaintext Wi-Fi workflow. No automatic
import or deletion on the recipient is implied.

## Codes, states and polling

`LogShareValidatorV1.validateRequest`, `validateStatus` and `validateReview` return
`ContractValidationResult`. They validate metadata/creator shape, not bytes, one-shot flags,
authorization, wearer consent, host status truthfulness or recipient acknowledgement. A valid
error parcel is structurally valid but not successful: always branch on `code == OK`.

| Code | Number | Meaning |
|---|---:|---|
| `OK` / `ACCEPTED` | 0 | stage queued, status/review/cancel accepted according to method |
| `UNSUPPORTED` | 1 | capability not supported |
| `INVALID_REQUEST` | 2 | invalid request metadata |
| `TOO_LARGE` | 3 | declared/actual data exceeds admitted limit |
| `REPLAYED_REQUEST` | 4 | previously used ID; no new work |
| `UNAUTHORIZED` | 5 | caller not authorized |
| `INACTIVE` | 6 | binding inactive |
| `BUSY` | 7 | resource or concurrency limit |
| `UNAVAILABLE` | 8 | host capability/review unavailable |
| `FAILED` | 9 | operation failed; do not infer delivery outcome |
| `NOT_FOUND` | 10 | no request for this binding |
| `NOT_READY` | 11 | review not yet available |
| `EXPIRED` | 12 | review/stage lifetime ended |
| `TOO_LATE` | 13 | cancellation cannot guarantee no transfer |

Stage returns `ACCEPTED`, `UNSUPPORTED`, `INVALID_REQUEST`, `TOO_LARGE`,
`REPLAYED_REQUEST`, `UNAUTHORIZED`, `INACTIVE`, `BUSY`, `UNAVAILABLE`, or `FAILED`.
Once admitted, failures during background copy are reflected in status. `getStatus` returns
`OK`, `INVALID_REQUEST`, `UNAUTHORIZED`, `INACTIVE`, `NOT_FOUND`, `BUSY`, `UNAVAILABLE`,
or `FAILED`; non-OK status always has `STATE_NONE=0`. `getReview` returns `OK`,
`UNSUPPORTED`, `INVALID_REQUEST`, `UNAUTHORIZED`, `INACTIVE`, `NOT_FOUND`, `NOT_READY`,
`EXPIRED`, `BUSY`, `UNAVAILABLE`, or `FAILED`. `cancel` returns `OK`, `INVALID_REQUEST`,
`UNAUTHORIZED`, `INACTIVE`, `NOT_FOUND`, `BUSY`, `TOO_LATE`, `UNAVAILABLE`, or `FAILED`.
Unknown codes/states fail closed.

| State on `OK` status | Number | Meaning |
|---|---:|---|
| `STAGING` | 1 | Background copy/validation pending |
| `READY` | 2 | Private snapshot ready for host review |
| `REVIEWING` | 3 | Host-owned review/picker open or pending |
| `SENDING` | 4 | Transfer started; may already have uploaded |
| `RECEIVED` | 5 | Recipient explicitly acknowledged receipt |
| `REJECTED` | 6 | Recipient explicitly rejected offer |
| `UNCONFIRMED` | 7 | No recipient acknowledgement within 120 seconds |
| `TRANSFER_FAILED` | 8 | Staging or transfer failed; upload may have occurred |
| `CANCELLED` | 9 | Cancelled before transfer |
| `STAGE_EXPIRED` | 10 | Stage/review expired before transfer |

Call `getStatus` on a worker only while the UI is visible, at intervals of at least five
seconds. `RECEIVED`/`REJECTED` require real recipient protocol acknowledgement; transport
enqueue/HTTP success alone is not receipt. `UNCONFIRMED`, `TRANSFER_FAILED`, disconnect or
timeout must not be presented as proof of non-delivery. `cancel` returning `OK` guarantees
the host prevented transfer; after sending starts it returns `TOO_LATE`, not successful
cancellation. Teardown revokes plugin access; it does not claim to undo a started transfer.

The host and plugin must test real Binder descriptor transfer, foreground review, session
revocation, contact selection and actual acknowledgement on target Android devices. Robolectric
parcel tests cannot validate usable cross-process file-descriptor contents or transfer behavior.
