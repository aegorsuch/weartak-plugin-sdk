package com.weartak.plugin.sdk.commands.confirmation.v1;

import com.weartak.plugin.sdk.commands.confirmation.v1.VoiceCommandPolicyV1;
import com.weartak.plugin.sdk.commands.confirmation.v1.VoiceCommandConfirmationLaunchV1;

/** Optional host-owned contextual confirmation; never accepts approval from the caller. */
interface IVoiceCommandConfirmationHostV1 {
    VoiceCommandPolicyV1 getPolicy(String commandId, String catalogRevision);
    /** Lookup only: request must already be validated and staged by commands.v1 invoke. */
    VoiceCommandConfirmationLaunchV1 getLaunch(String requestId);
    /** Authenticated per-binding opt-in BEFORE catalog/invoke; idempotent after success. */
    int enableInContext();
}
