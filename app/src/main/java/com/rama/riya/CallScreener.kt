package com.rama.riya

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.ContactsContract
import android.net.Uri
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.CallScreeningService.CallResponse

/**
 * Screens incoming calls BEFORE the phone rings:
 * - Saved contacts: allowed through normally so the phone rings right away.
 * - Unknown numbers (when Call Guard is enabled): silenced at the system ringtone level
 *   so the phone does NOT ring for you while Dhawni screens the caller silently in the background.
 */
class CallScreener : CallScreeningService() {
    private fun isSavedContact(number: String?): Boolean {
        if (number.isNullOrBlank()) return false
        if (ContactCache.quickName(number) != null) return true
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return false
        return try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup._ID), null, null, null)?.use { it.moveToFirst() } ?: false
        } catch (e: Throwable) { false }
    }

    override fun onScreenCall(details: Call.Details) {
        var silence = false
        try {
            val incoming = Build.VERSION.SDK_INT < 29 || details.callDirection == Call.Details.DIRECTION_INCOMING
            val num = details.handle?.schemeSpecificPart
            if (incoming) {
                val sp = getSharedPreferences("riya", Context.MODE_PRIVATE)
                val guardOn = sp.getBoolean("call_guard", true)
                val known = isSavedContact(num)
                if (guardOn && !known) {
                    silence = true
                }
                RiyaService.instance?.onScreenedNumber(num, silence)
            }
        } catch (e: Throwable) { }
        try {
            val resp = CallResponse.Builder()
                .setSilenceCall(silence)
                .build()
            respondToCall(details, resp)
        } catch (e: Throwable) {
            try { respondToCall(details, CallResponse.Builder().build()) } catch (_: Throwable) { }
        }
    }
}
