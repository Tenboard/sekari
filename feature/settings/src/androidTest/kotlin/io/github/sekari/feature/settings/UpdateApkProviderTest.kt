package io.github.sekari.feature.settings

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class UpdateApkProviderTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun sharesOnlyTheVerifiedDirectoryWithTheSystemInstallerForReading() {
        val apk = File(context.cacheDir, "app-updates/verified/sekari.apk")
        val intent = checkNotNull(context.apkInstallerIntent(apk))
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("application/vnd.android.package-archive", intent.type)
        assertEquals("content://${context.packageName}.updates/apk/sekari.apk", intent.dataString)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, intent.flags)
        val manager = context.packageManager
        val target = manager.getActivityInfo(checkNotNull(intent.component), 0)
        assertTrue(target.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0)
        val provider = checkNotNull(manager.resolveContentProvider("${context.packageName}.updates", 0))
        assertFalse(provider.exported)
        assertTrue(provider.grantUriPermissions)
        for (other in listOf("app-updates/sekari.part.apk", "private.txt", "app-updates/verified/../other.apk")) {
            assertThrows(IllegalArgumentException::class.java) {
                context.apkInstallerIntent(File(context.cacheDir, other))
            }
        }
    }

    @Test
    fun opensOnlyTheInstallSourceSettingsForThisAppWithoutGrantingFileAccess() {
        val intent = checkNotNull(context.installSettingsIntent())
        assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, intent.action)
        assertEquals("package:${context.packageName}", intent.dataString)
        assertEquals(0, intent.flags)
        val target = context.packageManager.getActivityInfo(checkNotNull(intent.component), 0)
        assertTrue(target.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0)
    }
}
