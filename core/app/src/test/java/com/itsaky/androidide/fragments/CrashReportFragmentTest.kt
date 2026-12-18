package com.itsaky.androidide.fragments

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.widget.Button
import androidx.fragment.app.FragmentActivity
import com.itsaky.androidide.R
import com.itsaky.androidide.buildinfo.BuildInfo
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w360dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CrashReportFragmentTest {

  @Test
  fun rendersTheCrashScreenAndReportsTheTrace() {
    val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
    activity.setTheme(R.style.Theme_AndroidIDE)

    val fragment = CrashReportFragment.newInstance("java.lang.RuntimeException: demo")
    activity.supportFragmentManager
      .beginTransaction()
      .replace(android.R.id.content, fragment)
      .commitNow()

    activity.window.decorView.captureRoboImage()

    activity.findViewById<Button>(R.id.report_button).performClick()

    val started: Intent = Shadows.shadowOf(activity).nextStartedActivity
    assertEquals(Intent.ACTION_VIEW, started.action)
    assertEquals(Uri.parse("${BuildInfo.REPO_URL}/issues"), started.data)
  }
}
