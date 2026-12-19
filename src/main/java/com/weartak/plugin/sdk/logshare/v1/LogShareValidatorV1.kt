package com.weartak.plugin.sdk.logshare.v1

import android.os.Build
import com.weartak.plugin.sdk.logshare.v1.LogShareContractV1 as C
import com.weartak.plugin.sdk.validation.ContractIssue
import com.weartak.plugin.sdk.validation.ContractValidationResult

/** Metadata and host-capability checks only; descriptor, file and host policy require host validation. */
object LogShareValidatorV1 {
    private val requestIdPattern = Regex("[A-Za-z0-9._:/-]{1,${C.MAX_REQUEST_ID_LENGTH}}")
    private val statusCodes = setOf(C.OK, C.INVALID_REQUEST, C.UNAUTHORIZED, C.INACTIVE, C.NOT_FOUND, C.BUSY, C.UNAVAILABLE, C.FAILED)
    private val reviewCodes = setOf(
        C.OK, C.UNSUPPORTED, C.INVALID_REQUEST, C.UNAUTHORIZED, C.INACTIVE,
        C.NOT_FOUND, C.NOT_READY, C.EXPIRED, C.BUSY, C.UNAVAILABLE, C.FAILED,
    )

    fun validateRequest(request: LogShareRequestV1?): ContractValidationResult<LogShareRequestV1> {
        if (request == null || !requestIdPattern.matches(request.requestId)) {
            return error("request_id", "Request requires a valid opaque ID")
        }
        if (request.payloadLengthBytes !in 1..C.MAX_LOG_BYTES) {
            return error("payload_length", "Log length must be within the 1 MiB limit")
        }
        return ContractValidationResult.Ok(request)
    }

    fun validateStatus(status: LogShareStatusV1?, requestId: String): ContractValidationResult<LogShareStatusV1> {
        if (!requestIdPattern.matches(requestId) || status == null || status.requestId != requestId) {
            return error("status_request", "Status must match a valid request ID")
        }
        if (status.code !in statusCodes) return error("status_code", "Unknown status code")
        if ((status.code == C.OK && status.state !in C.STAGING..C.STAGE_EXPIRED) ||
            (status.code != C.OK && status.state != C.STATE_NONE)
        ) return error("status_state", "Status code and state are inconsistent")
        return ContractValidationResult.Ok(status)
    }

    fun validateReview(
        review: LogShareReviewV1?,
        requestId: String,
        hostPackageName: String,
        hostUid: Int,
        nowElapsedRealtimeMillis: Long,
    ): ContractValidationResult<LogShareReviewV1> {
        if (!requestIdPattern.matches(requestId) || review == null || review.requestId != requestId) {
            return error("review_request", "Review must match a valid request ID")
        }
        if (review.code !in reviewCodes) return error("review_code", "Unknown review code")
        if (review.code != C.OK) {
            return if (review.reviewIntent == null && review.expiresAtElapsedRealtimeMillis == 0L) {
                ContractValidationResult.Ok(review)
            } else error("review_error", "Failed review cannot carry a capability or expiry")
        }
        val pending = review.reviewIntent ?: return error("review_intent", "Successful review requires a host capability")
        if (nowElapsedRealtimeMillis < 0 ||
            review.expiresAtElapsedRealtimeMillis <= nowElapsedRealtimeMillis ||
            review.expiresAtElapsedRealtimeMillis - nowElapsedRealtimeMillis > C.MAX_STAGE_LIFETIME_MS
        ) return error("review_expiry", "Capability expired or exceeds maximum remaining lifetime")
        if (hostPackageName.isBlank() || hostUid < 0 || pending.creatorPackage != hostPackageName || pending.creatorUid != hostUid) {
            return error("review_creator", "Capability creator does not match authenticated host")
        }
        if (Build.VERSION.SDK_INT < C.MIN_REVIEW_API) {
            return error("review_platform", "API 31 or newer required to verify capability activity type and immutability")
        }
        if (!pending.isImmutable || !pending.isActivity) {
            return error("review_intent", "Review capability must be an immutable activity PendingIntent")
        }
        return ContractValidationResult.Ok(review)
    }

    private fun error(code: String, message: String) = ContractValidationResult.Err(ContractIssue(code, message))
}
