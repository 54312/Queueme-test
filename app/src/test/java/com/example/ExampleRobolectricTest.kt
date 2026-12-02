package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ads.QueueAdManager
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("QueueMe", appName)
  }

  @Test
  fun `ad manager uses official Google test units in debug and configured units in release`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    assertEquals(
      QueueAdManager.TEST_BANNER_AD_UNIT_ID,
      QueueAdManager.resolveBannerAdUnitId(context, isDebug = true)
    )
    assertEquals(
      QueueAdManager.TEST_INTERSTITIAL_AD_UNIT_ID,
      QueueAdManager.resolveInterstitialAdUnitId(context, isDebug = true)
    )
    assertEquals(
      context.getString(R.string.admob_banner_ad_unit_id).trim(),
      QueueAdManager.resolveBannerAdUnitId(context, isDebug = false)
    )
    assertEquals(
      context.getString(R.string.admob_interstitial_ad_unit_id).trim(),
      QueueAdManager.resolveInterstitialAdUnitId(context, isDebug = false)
    )
  }
}
