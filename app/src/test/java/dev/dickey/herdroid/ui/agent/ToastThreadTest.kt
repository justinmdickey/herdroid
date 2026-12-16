package dev.dickey.herdroid.ui.agent

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast

/** #45 follow-up: a failed End is reported from a background thread, and a Toast made there crashed the app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ToastThreadTest {
    @Test fun `a message from a background thread is shown instead of crashing`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var failure: Throwable? = null
        val t = Thread { try { toastOnMain(context, "Could not end it") } catch (e: Throwable) { failure = e } }
        t.start(); t.join()
        ShadowLooper.idleMainLooper()
        assertEquals(null, failure)
        assertEquals("Could not end it", ShadowToast.getTextOfLatestToast())
    }
}
