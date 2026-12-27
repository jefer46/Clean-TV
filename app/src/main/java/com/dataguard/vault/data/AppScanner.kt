package com.dataguard.vault.data

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.view.accessibility.AccessibilityManager
import androidx.core.app.NotificationManagerCompat

enum class Access(val label: String, val special: Boolean = false) {
    ACCESSIBILITY("Aksesibilitas (bisa membaca layar)", true),
    NOTIFICATIONS("Membaca notifikasi", true),
    SMS("SMS"),
    CONTACTS("Kontak"),
    LOCATION("Lokasi"),
    MICROPHONE("Mikrofon"),
    CAMERA("Kamera"),
    CALLS("Riwayat panggilan"),
    STORAGE("Foto & file"),
}

data class ScannedApp(
    val name: String,
    val packageName: String,
    val isSystem: Boolean,
    val hasIcon: Boolean,
    val access: Set<Access>,
)

/** Lists what other apps are currently allowed to reach. Everything stays on the phone. */
object AppScanner {
    private val permissions = mapOf(
        Manifest.permission.READ_SMS to Access.SMS,
        Manifest.permission.RECEIVE_SMS to Access.SMS,
        Manifest.permission.READ_CONTACTS to Access.CONTACTS,
        Manifest.permission.ACCESS_FINE_LOCATION to Access.LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION to Access.LOCATION,
        Manifest.permission.RECORD_AUDIO to Access.MICROPHONE,
        Manifest.permission.CAMERA to Access.CAMERA,
        Manifest.permission.READ_CALL_LOG to Access.CALLS,
        Manifest.permission.READ_EXTERNAL_STORAGE to Access.STORAGE,
        "android.permission.READ_MEDIA_IMAGES" to Access.STORAGE,
        "android.permission.READ_MEDIA_VIDEO" to Access.STORAGE,
    )

    fun scan(context: Context): List<ScannedApp> {
        val pm = context.packageManager
        val listeners = NotificationManagerCompat.getEnabledListenerPackages(context)
        val accessibility = context.getSystemService(AccessibilityManager::class.java)
            .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .mapNotNull { it.resolveInfo?.serviceInfo?.packageName }.toSet()

        @Suppress("DEPRECATION")
        return pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)
            .filter { it.packageName != context.packageName }
            .mapNotNull { info ->
                val app = info.applicationInfo ?: return@mapNotNull null
                val access = granted(info).toMutableSet()
                if (info.packageName in listeners) access += Access.NOTIFICATIONS
                if (info.packageName in accessibility) access += Access.ACCESSIBILITY
                if (access.isEmpty()) return@mapNotNull null
                ScannedApp(
                    name = app.loadLabel(pm).toString(),
                    packageName = info.packageName,
                    isSystem = app.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                    hasIcon = pm.getLaunchIntentForPackage(info.packageName) != null,
                    access = access.toSortedSet(),
                )
            }
            .sortedWith(
                compareByDescending<ScannedApp> { a -> a.access.count { it.special } }
                    .thenByDescending { it.access.size }
                    .thenBy { it.name.lowercase() }
            )
    }

    private fun granted(info: PackageInfo): Set<Access> {
        val names = info.requestedPermissions ?: return emptySet()
        val flags = info.requestedPermissionsFlags ?: return emptySet()
        return names.indices
            .filter { flags[it] and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0 }
            .mapNotNull { permissions[names[it]] }.toSet()
    }
}
