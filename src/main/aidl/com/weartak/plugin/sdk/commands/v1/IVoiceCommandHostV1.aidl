package com.weartak.plugin.sdk.commands.v1;

import com.weartak.plugin.sdk.commands.v1.VoiceCommandCatalogV1;
import com.weartak.plugin.sdk.commands.v1.VoiceCommandRequestV1;
import com.weartak.plugin.sdk.commands.v1.VoiceCommandResultV1;

/** Optional host-owned local command control. See VoiceCommandContractV1 for mandatory policy. */
interface IVoiceCommandHostV1 {
    /** Null cursor starts a snapshot; subsequent cursors belong to that snapshot and caller. */
    VoiceCommandCatalogV1 getCatalog(@nullable String cursor);
    /** Synchronous local dispatch result, not proof of downstream delivery or UI visibility. */
    VoiceCommandResultV1 invoke(in VoiceCommandRequestV1 request);
}
