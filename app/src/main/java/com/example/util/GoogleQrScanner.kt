package com.example.util

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

data class QrJoinPayload(
    val shopId: String? = null,
    val shortCode: String = ""
)

object GoogleQrScanner {

    private val SHOP_ID_PARAM_REGEX = Regex("(?:^|[?&])shopId=([a-zA-Z0-9_\\-]+)(?:&|$)")
    private val CODE_PARAM_REGEX = Regex("(?:^|[?&])code=(\\d{4,6})(?:&|$)")
    private val STANDALONE_CODE_REGEX = Regex("\\d{4,6}")

    fun parseQrPayload(raw: String): QrJoinPayload {
        val clean = raw.trim()
        val shopId = SHOP_ID_PARAM_REGEX.find(clean)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
        val paramCode = CODE_PARAM_REGEX.find(clean)?.groupValues?.get(1)
        if (paramCode != null) {
            return QrJoinPayload(shopId = shopId, shortCode = paramCode)
        }
        val withoutShopId = clean.replace(SHOP_ID_PARAM_REGEX, "")
        val standaloneCode = STANDALONE_CODE_REGEX.find(withoutShopId)?.value.orEmpty()
        return QrJoinPayload(
            shopId = shopId,
            shortCode = standaloneCode.ifBlank { if (shopId == null) clean else "" }
        )
    }

    fun extractShopCode(raw: String): String {
        val parsed = parseQrPayload(raw)
        return parsed.shortCode.ifBlank { raw.trim() }
    }

    fun scan(
        activity: Activity,
        onSuccess: (String) -> Unit,
        onCancelled: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        try {
            val options = GmsBarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .enableAutoZoom()
                .build()

            val scanner = GmsBarcodeScanning.getClient(activity, options)
            scanner.startScan()
                .addOnSuccessListener { barcode ->
                    val rawValue = barcode.rawValue ?: barcode.displayValue ?: ""
                    if (rawValue.isNotBlank()) {
                        triggerScanFeedback(activity)
                        onSuccess(rawValue)
                    } else {
                        onFailure(Exception("Empty QR code"))
                    }
                }
                .addOnCanceledListener {
                    onCancelled()
                }
                .addOnFailureListener { exception ->
                    Log.e("GoogleQrScanner", "Scan failed: ${exception.message}", exception)
                    onFailure(exception)
                }
        } catch (e: Exception) {
            Log.e("GoogleQrScanner", "Failed to start scanner: ${e.message}", e)
            onFailure(e)
        }
    }

    private fun triggerScanFeedback(context: Context) {
        try {
            val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 150)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vibratorManager?.defaultVibrator?.vibrate(
                    VibrationEffect.createOneShot(100, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                @Suppress("DEPRECATION")
                vibrator?.vibrate(100)
            }
        } catch (_: Exception) {}
    }
}
