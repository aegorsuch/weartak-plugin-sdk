package com.weartak.plugin.sdk.takgpt.v1;

import com.weartak.plugin.sdk.takgpt.v1.TakGptStateV1;

/** Optional host-owned TAK GPT discovery and chat navigation control. */
interface ITakGptHostV1 {
    TakGptStateV1 getState();
    int openChat();
}
