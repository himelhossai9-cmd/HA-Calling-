package com.example.telecom

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import com.example.model.SimSlotInfo

sealed class SimCallResult {
    data class Placed(val usedSlotLabel: String, val usedActionDialFallback: Boolean = false) : SimCallResult()
    data class Error(val message: String) : SimCallResult()
}

class SimCallManager(private val context: Context) {

    fun loadAvailableSimSlots(): List<SimSlotInfo> {
        val hasPhoneState = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasPhoneState) return emptyList()

        val slots = mutableListOf<SimSlotInfo>()
        try {
            val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            val accounts: List<PhoneAccountHandle> = telecomManager?.callCapablePhoneAccounts ?: emptyList()

            val subManager = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            @Suppress("MissingPermission")
            val activeSubs = subManager?.activeSubscriptionInfoList ?: emptyList()

            if (activeSubs.isNotEmpty()) {
                activeSubs.sortedBy { it.simSlotIndex }.forEach { sub ->
                    val matchingHandle = accounts.firstOrNull { handle ->
                        handle.id == sub.subscriptionId.toString() ||
                            handle.id.contains(sub.iccId ?: "---", ignoreCase = true)
                    } ?: accounts.getOrNull(sub.simSlotIndex)

                    val carrier = sub.carrierName?.toString()?.trim().orEmpty()
                    val display = sub.displayName?.toString()?.trim().orEmpty()
                    @Suppress("DEPRECATION")
                    val number = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        subManager?.getPhoneNumber(sub.subscriptionId)
                    } else {
                        sub.number
                    }

                    slots.add(
                        SimSlotInfo(
                            subscriptionId = sub.subscriptionId,
                            slotIndex = sub.simSlotIndex,
                            displayName = display.ifBlank { "SIM ${sub.simSlotIndex + 1}" },
                            carrierName = carrier.ifBlank { display.ifBlank { "Mobile Network" } },
                            phoneNumber = number?.takeIf { it.isNotBlank() },
                            phoneAccountId = matchingHandle?.id
                        )
                    )
                }
            } else if (accounts.isNotEmpty()) {
                accounts.forEachIndexed { idx, handle ->
                    val acct = telecomManager?.getPhoneAccount(handle)
                    val label = acct?.label?.toString()?.trim().orEmpty()
                    slots.add(
                        SimSlotInfo(
                            subscriptionId = idx + 1,
                            slotIndex = idx,
                            displayName = label.ifBlank { "SIM ${idx + 1}" },
                            carrierName = label.ifBlank { "SIM ${idx + 1}" },
                            phoneNumber = null,
                            phoneAccountId = handle.id
                        )
                    )
                }
            }
        } catch (_: SecurityException) {
            return emptyList()
        } catch (_: Throwable) {
            return emptyList()
        }
        return slots
    }

    fun placeSimCall(rawNumber: String, selectedSlot: SimSlotInfo?): SimCallResult {
        val cleaned = rawNumber.trim()
        if (cleaned.isEmpty()) {
            return SimCallResult.Error("Enter a phone number to call.")
        }

        val telUri = Uri.fromParts("tel", cleaned, null)
        val hasCallPhone = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasCallPhone) {
            return try {
                val dialIntent = Intent(Intent.ACTION_DIAL, telUri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(dialIntent)
                SimCallResult.Placed(
                    usedSlotLabel = selectedSlot?.shortSummary ?: "System Dialer",
                    usedActionDialFallback = true
                )
            } catch (t: Throwable) {
                SimCallResult.Error("Cannot open dialer: ${t.localizedMessage ?: "No phone app"}")
            }
        }

        // Primary path: Android TelecomManager.placeCall with explicit SIM PhoneAccountHandle
        try {
            val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            val hasPhoneState = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_PHONE_STATE
            ) == PackageManager.PERMISSION_GRANTED

            if (telecomManager != null && hasPhoneState) {
                val handles = telecomManager.callCapablePhoneAccounts
                val chosenHandle = if (selectedSlot != null) {
                    handles.firstOrNull { it.id == selectedSlot.phoneAccountId }
                        ?: handles.getOrNull(selectedSlot.slotIndex)
                } else {
                    handles.firstOrNull()
                }

                val extras = Bundle()
                if (chosenHandle != null) {
                    extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, chosenHandle)
                }
                telecomManager.placeCall(telUri, extras)
                return SimCallResult.Placed(
                    usedSlotLabel = selectedSlot?.shortSummary ?: "Default SIM"
                )
            }
        } catch (_: SecurityException) {
            // Fall through to ACTION_CALL intent
        } catch (_: Throwable) {
            // Fall through to ACTION_CALL intent
        }

        // Secondary path: Intent.ACTION_CALL with dual-SIM OEM extras
        return try {
            val callIntent = Intent(Intent.ACTION_CALL, telUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (selectedSlot != null) {
                    putExtra("com.android.phone.extra.slot", selectedSlot.slotIndex)
                    putExtra("simSlot", selectedSlot.slotIndex)
                    putExtra("subscription", selectedSlot.subscriptionId)
                }
            }
            context.startActivity(callIntent)
            SimCallResult.Placed(
                usedSlotLabel = selectedSlot?.shortSummary ?: "Default SIM"
            )
        } catch (t: Throwable) {
            SimCallResult.Error("SIM call failed: ${t.localizedMessage ?: "Telephony unavailable"}")
        }
    }
}
