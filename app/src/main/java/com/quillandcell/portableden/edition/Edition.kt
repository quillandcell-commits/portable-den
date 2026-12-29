package com.quillandcell.portableden.edition

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.quillandcell.portableden.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.MessageDigest

/**
 * Which edition this is, and whether Lite's power features are unlocked.
 *
 * Portable Den Lite has no in-app purchase: it unlocks itself while the paid Portable Den is
 * installed on the same phone. Both the package name and its signing certificate are checked
 * (see FULL_CERTS in app/build.gradle.kts), so another app can't pose as Portable Den. The check
 * is repeated every time a screen comes back, so the unlock takes effect without a restart.
 */
object Edition {
    val isLite: Boolean = BuildConfig.LITE

    const val FULL_PACKAGE = "com.quillandcell.portableden"
    const val LITE_PACKAGE = "com.quillandcell.portableden.lite"
    /** Lite's data, read once by Portable Den to bring saves over (edition/LiteExportProvider.kt). */
    const val LITE_EXPORT_AUTHORITY = "$LITE_PACKAGE.export"
    const val FULL_NAME = "Portable Den"
    const val LITE_NAME = "Portable Den Lite"

    private val fullCerts = certs(BuildConfig.FULL_CERTS)
    private val liteCerts = certs(BuildConfig.LITE_CERTS)

    private val _unlocked = MutableStateFlow(!isLite)
    /** True in Portable Den, and in Lite while a genuine Portable Den is installed. */
    val unlocked: StateFlow<Boolean> = _unlocked
    @Volatile private var checked = !isLite

    /** Checks again (cheap: one package lookup). Call when a screen resumes. */
    fun refresh(context: Context): Boolean {
        val now = !isLite || fullInstalled(context)
        checked = true
        _unlocked.value = now
        return now
    }

    /** True when a power feature must stay locked (Lite without Portable Den). */
    fun locked(context: Context): Boolean {
        if (!isLite) return false
        if (!checked) refresh(context)
        return !_unlocked.value
    }

    fun fullInstalled(context: Context) = genuine(context, FULL_PACKAGE, fullCerts)
    fun liteInstalled(context: Context) = genuine(context, LITE_PACKAGE, liteCerts)

    /** [packageName] is installed and signed with one of [allowed] (SHA-256, upper-case hex). */
    fun genuine(context: Context, packageName: String, allowed: Set<String>): Boolean = runCatching {
        val pm = context.packageManager
        if (Build.VERSION.SDK_INT >= 28) {
            // Installed and switched on: a Portable Den the player disabled doesn't count.
            if (!pm.getApplicationInfo(packageName, 0).enabled) return@runCatching false
            allowed.any { pm.hasSigningCertificate(packageName, hex(it), PackageManager.CERT_INPUT_SHA256) }
        } else {
            if (!pm.getApplicationInfo(packageName, 0).enabled) return@runCatching false
            @Suppress("DEPRECATION")
            val sigs = pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES).signatures.orEmpty()
            sigs.isNotEmpty() && sigs.all { sha256(it.toByteArray()) in allowed }
        }
    }.getOrDefault(false)

    /** Opens Portable Den if it's installed, otherwise its Google Play page. */
    fun openFull(context: Context) {
        if (fullInstalled(context)) {
            context.packageManager.getLaunchIntentForPackage(FULL_PACKAGE)?.let {
                if (runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
            }
        }
        // Google Play itself (not whichever store answers market:// first), else its web page.
        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$FULL_PACKAGE"))
            .setPackage("com.android.vending").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(market)
        } catch (_: ActivityNotFoundException) {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$FULL_PACKAGE"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    internal fun certs(list: String): Set<String> =
        list.split(',').map { it.replace(":", "").trim().uppercase() }.filter { it.length == 64 }.toSet()

    internal fun hex(s: String): ByteArray = ByteArray(s.length / 2) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }

    internal fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02X".format(it) }
}
