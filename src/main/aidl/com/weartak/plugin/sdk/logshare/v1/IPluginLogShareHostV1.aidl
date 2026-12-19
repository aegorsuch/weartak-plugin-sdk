package com.weartak.plugin.sdk.logshare.v1;

import android.os.ParcelFileDescriptor;
import com.weartak.plugin.sdk.logshare.v1.LogShareRequestV1;
import com.weartak.plugin.sdk.logshare.v1.LogShareStatusV1;
import com.weartak.plugin.sdk.logshare.v1.LogShareReviewV1;

/** Optional host-owned log staging and wearer-directed delivery. No silent send or caller recipient. */
interface IPluginLogShareHostV1 {
    /** ACCEPTED only queues bounded staging; implementations must not read on the Binder thread. */
    int stage(in LogShareRequestV1 request, in ParcelFileDescriptor payload);
    LogShareStatusV1 getStatus(String requestId);
    /** Issue only from READY; repeat lookup may return its existing unconsumed capability. */
    LogShareReviewV1 getReview(String requestId);
    /** Cancellation is guaranteed only when the host returns OK before transfer starts. */
    int cancel(String requestId);
}
