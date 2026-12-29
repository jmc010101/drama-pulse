package com.kineticafeel.push

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PushNotificationIconAndroidTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun smallIconRendersTheReelPerksLogo() {
        val icon = checkNotNull(ResidentNotifications.startupFallback(context).smallIcon.loadDrawable(context))
        val bitmap = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, bitmap.width, bitmap.height)
        icon.draw(Canvas(bitmap))

        assertTrue("R stem is visible", Color.alpha(bitmap.getPixel(4, 19)) > 200)
        assertTrue("R diagonal leg is visible", Color.alpha(bitmap.getPixel(17, 20)) > 200)
        assertEquals("Play triangle is transparent", 0, Color.alpha(bitmap.getPixel(10, 8)))
        assertEquals("Gap below the bowl is transparent", 0, Color.alpha(bitmap.getPixel(10, 19)))
    }

    @Test fun firebaseDefaultUsesTheSameSmallIcon() {
        val metadata = context.packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA).metaData
        val firebaseIcon = metadata.getInt("com.google.firebase.messaging.default_notification_icon")

        assertEquals(ResidentNotifications.startupFallback(context).smallIcon.resId, firebaseIcon)
    }
}
