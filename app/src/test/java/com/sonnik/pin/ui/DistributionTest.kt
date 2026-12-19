package com.sonnik.pin.ui

import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.sonnik.pin.BuildConfig
import com.sonnik.pin.PinApp
import com.sonnik.pin.engine.Feature
import com.sonnik.pin.engine.ReleaseInfo
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DistributionTest {
    @Test fun permissionsAndLibrariesMatchDistribution() {
        val app = ApplicationProvider.getApplicationContext<PinApp>()
        val permissions = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions.orEmpty()
        for (permission in listOf("android.permission.INTERNET", "android.permission.REQUEST_INSTALL_PACKAGES", "com.sonnik.ecosystem.permission.READ_DATA")) {
            assertEquals(permission, !BuildConfig.FDROID, permission in permissions)
        }
        val provider = app.packageManager.resolveContentProvider("com.sonnik.pin.ecosystem", 0)
        assertEquals(!BuildConfig.FDROID, provider != null)
        val hasGoogle = runCatching { Class.forName("com.google.android.gms.auth.api.identity.Identity", false, javaClass.classLoader) }.isSuccess
        assertEquals(!BuildConfig.FDROID, hasGoogle)
        if (BuildConfig.FDROID) {
            assertFalse(app.featureSettings.isOn(Feature.DRIVE_NETWORK))
            app.updates.enabled = true
            val vm = PinViewModel(app)
            vm.checkUpdatesNow()
            vm.downloadUpdate(ReleaseInfo("v9.9", "", "https://example.invalid/x.apk", ""))
            assertNull(vm.updateCheck.value)
            assertEquals(UpdateDownloadState.Idle, vm.updateDownload.value)
        }
    }
}
