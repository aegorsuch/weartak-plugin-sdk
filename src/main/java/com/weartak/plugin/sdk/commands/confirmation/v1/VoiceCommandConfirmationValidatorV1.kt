package com.weartak.plugin.sdk.commands.confirmation.v1

import android.os.Build
import com.weartak.plugin.sdk.commands.confirmation.v1.VoiceCommandConfirmationContractV1 as C
import com.weartak.plugin.sdk.commands.v1.VoiceCommandRequestV1
import com.weartak.plugin.sdk.commands.v1.VoiceCommandV1
import com.weartak.plugin.sdk.commands.v1.VoiceCommandValidatorV1
import com.weartak.plugin.sdk.validation.ContractIssue
import com.weartak.plugin.sdk.validation.ContractValidationResult

/** Client-side shape/creator checks only; cannot establish server-side one-shot/session policy. */
object VoiceCommandConfirmationValidatorV1 {
    private val policyCodes = setOf(
        C.OK, C.UNSUPPORTED, C.UNAUTHORIZED, C.INACTIVE, C.INVALID_REQUEST,
        C.NOT_FOUND, C.STALE_CATALOG, C.BUSY, C.FAILED, C.UNCLASSIFIED,
    )
    private val launchCodes = policyCodes + setOf(C.EXPIRED, C.CONSUMED)

    fun validatePolicy(
        policy: VoiceCommandPolicyV1?,
        command: VoiceCommandV1,
        catalogRevision: String,
    ): ContractValidationResult<VoiceCommandPolicyV1> {
        val validation = VoiceCommandValidatorV1.validateCommand(command)
        if (validation is ContractValidationResult.Err) return validation
        if (policy == null || policy.code !in policyCodes) return error("policy_code", "Missing policy or unknown code")
        if (policy.commandId != command.commandId || policy.catalogRevision != catalogRevision ||
            !Regex("[A-Za-z0-9._:/-]{1,128}").matches(catalogRevision)
        ) return error("policy_snapshot", "Policy does not match command and valid catalog revision")
        if (policy.code != C.OK) {
            return if (policy.riskFlags == C.RISK_UNCLASSIFIED) ContractValidationResult.Ok(policy)
            else error("policy_error", "Failed policy must not claim a risk classification")
        }
        if (policy.riskFlags !in C.RISK_ROUTINE..C.RISK_ALL) {
            return error("policy_risk", "Unknown action risk is not dispatchable")
        }
        if (command.confirmationRequired != C.requiresConfirmation(policy.riskFlags) ||
            (command.readOnly && policy.riskFlags != C.RISK_ROUTINE)
        ) return error("policy_mismatch", "Catalog confirmation/read-only flags contradict host risk policy")
        return ContractValidationResult.Ok(policy)
    }

    fun validateLaunch(
        launch: VoiceCommandConfirmationLaunchV1?,
        request: VoiceCommandRequestV1,
        hostPackageName: String,
        hostUid: Int,
        nowElapsedRealtimeMillis: Long,
    ): ContractValidationResult<VoiceCommandConfirmationLaunchV1> {
        val validation = VoiceCommandValidatorV1.validateRequest(request)
        if (validation is ContractValidationResult.Err) return validation
        if (launch == null || launch.code !in launchCodes) return error("launch_code", "Missing launch result or unknown code")
        if (launch.requestId != request.requestId) return error("launch_request", "Launch result does not match request")
        if (launch.code != C.OK) {
            return if (launch.commandId == null && launch.pendingIntent == null && launch.expiresAtElapsedRealtimeMillis == 0L) {
                ContractValidationResult.Ok(launch)
            } else error("launch_error", "Failed launch result must not carry a capability, target or expiry")
        }
        if (launch.commandId != request.commandId || launch.pendingIntent == null) {
            return error("launch_target", "Successful launch requires the exact command and host capability")
        }
        if (nowElapsedRealtimeMillis < 0 || launch.expiresAtElapsedRealtimeMillis <= nowElapsedRealtimeMillis ||
            launch.expiresAtElapsedRealtimeMillis - nowElapsedRealtimeMillis > C.MAX_LIFETIME_MS
        ) return error("launch_expiry", "Capability expired or exceeds maximum remaining lifetime")
        if (hostPackageName.isBlank() || hostUid < 0 ||
            launch.pendingIntent.creatorPackage != hostPackageName || launch.pendingIntent.creatorUid != hostUid
        ) return error("launch_creator", "Capability creator does not match the authenticated host")
        if (Build.VERSION.SDK_INT < C.MIN_LAUNCH_API) {
            return error("launch_platform", "API 31 or newer required to verify capability activity type and immutability")
        }
        if (!launch.pendingIntent.isImmutable || !launch.pendingIntent.isActivity) {
            return error("launch_capability", "Host capability must be an immutable activity PendingIntent")
        }
        return ContractValidationResult.Ok(launch)
    }

    private fun error(code: String, message: String) = ContractValidationResult.Err(ContractIssue(code, message))
}
