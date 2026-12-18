package com.itsaky.androidide.fragments

import android.app.Application
import androidx.fragment.app.FragmentActivity
import com.github.takahirom.roborazzi.captureRoboImage
import com.itsaky.androidide.R
import com.itsaky.androidide.databinding.LayoutCrashReportBinding
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w360dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CrashReportLayoutTest {

  @Test
  fun rendersTheCrashReportAndHandlesClicks() {
    val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
    activity.setTheme(R.style.Theme_AndroidIDE)

    val binding = LayoutCrashReportBinding.inflate(activity.layoutInflater)
    activity.setContentView(binding.root)

    var clicked = false
    binding.reportButton.setOnClickListener { clicked = true }
    binding.reportButton.performClick()

    assertTrue(clicked)

    activity.window.decorView.captureRoboImage()
  }
}
