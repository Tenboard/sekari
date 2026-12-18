package io.github.sekari.feature.settings

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

internal class UpdateApkProvider : FileProvider()

internal fun Context.installSettingsIntent(): Intent? =
    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", packageName, null))
        .systemTarget(packageManager)

internal fun Context.apkInstallerIntent(apk: File): Intent? {
    val uri = FileProvider.getUriForFile(this, "$packageName.updates", apk)
    return Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .systemTarget(packageManager)
}

private fun Intent.systemTarget(manager: PackageManager): Intent? {
    val flags = PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY
    val target = manager.queryIntentActivities(this, flags).firstOrNull { it.activityInfo.exported } ?: return null
    return setClassName(target.activityInfo.packageName, target.activityInfo.name)
}
