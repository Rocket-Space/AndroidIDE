/*
 *  This file is part of AndroidIDE.
 *
 *  AndroidIDE is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  AndroidIDE is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *   along with AndroidIDE.  If not, see <https://www.gnu.org/licenses/>.
 */

@file:Suppress("UnstableApiUsage")

import com.itsaky.androidide.build.config.BuildConfig
import com.itsaky.androidide.desugaring.utils.JavaIOReplacements.applyJavaIOReplacements
import com.itsaky.androidide.plugins.AndroidIDEAssetsPlugin
import java.io.File
import java.util.Properties

plugins {
  id("com.itsaky.androidide.core-app")
  id("com.android.application")
  id("com.android.legacy-kapt")
  id("kotlin-parcelize")
  id("androidx.navigation.safeargs.kotlin")
  id("com.itsaky.androidide.desugaring")
}

apply {
  plugin(AndroidIDEAssetsPlugin::class.java)
}

buildscript {
  dependencies {
    classpath(libs.logging.logback.core)
    classpath(libs.composite.desugaringCore)
  }
}

android {
  namespace = BuildConfig.packageName

  defaultConfig {
    applicationId = BuildConfig.packageName
    vectorDrawables.useSupportLibrary = true
  }

  androidResources {
    generateLocaleConfig = true
  }

  buildTypes {
    release {
      isShrinkResources = true
    }
  }

  lint {
    abortOnError = false
    disable.addAll(arrayOf("VectorPath", "NestedWeights", "ContentDescription", "SmallSp"))
  }

  testOptions {
    unitTests.all {
      it.systemProperty("roborazzi.test.record", "true")
    }
  }
}

kapt {
  arguments {
    arg("eventBusIndex", "${BuildConfig.packageName}.events.AppEventsIndex")
  }
}

desugaring {
  replacements {
    includePackage(
      "org.eclipse.jgit",
    )

    applyJavaIOReplacements()
  }
}

dependencies {
  debugImplementation(libs.common.leakcanary)

  // Annotation processors
  kapt(libs.common.glide.ap)
  kapt(libs.google.auto.service)
  kapt(projects.annotation.processors)

  implementation(libs.common.editor)
  implementation(libs.common.utilcode)
  implementation(libs.common.glide)
  implementation(libs.common.jsoup)
  implementation(libs.common.kotlin.coroutines.android)
  implementation(libs.common.retrofit)
  implementation(libs.common.retrofit.gson)
  implementation(libs.common.charts)
  implementation(libs.common.hiddenApiBypass)
  implementation(libs.aapt2.common)

  implementation(libs.google.auto.service.annotations)
  implementation(libs.google.gson)
  implementation(libs.google.guava)

  // Git
  implementation(libs.git.jgit)

  // AndroidX
  implementation(libs.androidx.splashscreen)
  implementation(libs.androidx.annotation)
  implementation(libs.androidx.appcompat)
  implementation(libs.androidx.cardview)
  implementation(libs.androidx.constraintlayout)
  implementation(libs.androidx.coordinatorlayout)
  implementation(libs.androidx.drawer)
  implementation(libs.androidx.grid)
  implementation(libs.androidx.nav.fragment)
  implementation(libs.androidx.nav.ui)
  implementation(libs.androidx.preference)
  implementation(libs.androidx.recyclerview)
  implementation(libs.androidx.transition)
  implementation(libs.androidx.vectors)
  implementation(libs.androidx.animated.vectors)
  implementation(libs.androidx.work)
  implementation(libs.androidx.work.ktx)
  implementation(libs.google.material)
  implementation(libs.google.flexbox)

  // Kotlin
  implementation(libs.androidx.core.ktx)
  implementation(libs.common.kotlin)

  // Dependencies in composite build
  implementation(libs.composite.appintro)
  implementation(libs.composite.desugaringCore)
  implementation(libs.composite.javapoet)

  // Local projects here
  implementation(projects.core.actions)
  implementation(projects.core.common)
  implementation(projects.core.indexingApi)
  implementation(projects.core.indexingCore)
  implementation(projects.core.lspApi)
  implementation(projects.core.projects)
  implementation(projects.core.resources)
  implementation(projects.editor.impl)
  implementation(projects.editor.lexers)
  implementation(projects.event.eventbus)
  implementation(projects.event.eventbusAndroid)
  implementation(projects.event.eventbusEvents)
  implementation(projects.java.javacServices)
  implementation(projects.java.lsp)
  implementation(projects.logging.idestats)
  implementation(projects.logging.logsender)
  implementation(projects.termux.application)
  implementation(projects.termux.view)
  implementation(projects.termux.emulator)
  implementation(projects.termux.shared)
  implementation(projects.tooling.api)
  implementation(projects.tooling.pluginConfig)
  implementation(projects.utilities.buildInfo)
  implementation(projects.utilities.lookup)
  implementation(projects.utilities.preferences)
  implementation(projects.utilities.templatesApi)
  implementation(projects.utilities.templatesImpl)
  implementation(projects.utilities.treeview)
  implementation(projects.utilities.uidesigner)
  implementation(projects.utilities.xmlInflater)
  implementation(projects.xml.aaptcompiler)
  implementation(projects.xml.lsp)
  implementation(projects.xml.utils)

  // This is to build the tooling-api-impl project before the app is built
  // So we always copy the latest JAR file to assets
  compileOnly(projects.tooling.impl)

  testImplementation(projects.testing.unitTest)
  androidTestImplementation(projects.testing.androidTest)
}

val rustJniLibsDir = layout.buildDirectory.dir("rustJniLibs")

val cargoBuildAndroid =
  tasks.register<Exec>("cargoBuildAndroid") {
    group = "build"
    description = "Builds the Rust native libraries for Android."
    workingDir = rootProject.file("native")

    val linker =
      if (System.getenv("TERMUX_VERSION") != null) {
        File(System.getenv("PREFIX") ?: "/data/data/com.termux/files/usr", "bin/clang")
          .absolutePath
      } else {
        val sdkDir =
          System.getenv("ANDROID_HOME")
            ?: System.getenv("ANDROID_SDK_ROOT")
            ?: rootProject
              .file("local.properties")
              .takeIf { it.isFile }
              ?.let { props ->
                Properties().apply { props.inputStream().use(::load) }.getProperty("sdk.dir")
              }
            ?: throw GradleException("Android SDK directory not found")

        File(
            sdkDir,
            "ndk/${BuildConfig.ndkVersion}/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android26-clang"
          )
          .absolutePath
      }

    environment("CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER", linker)

    val rustFlags = System.getenv("RUSTFLAGS")
    environment(
      "RUSTFLAGS",
      listOfNotNull(rustFlags, "-C link-arg=-Wl,-z,max-page-size=16384").joinToString(" ")
    )

    commandLine(
      "cargo",
      "build",
      "--release",
      "-p",
      "androidide-search-jni",
      "--target",
      "aarch64-linux-android"
    )

    val outputDir = rustJniLibsDir.get().dir("arm64-v8a").asFile
    outputs.dir(outputDir)
    onlyIf {
      val abiProperty = findProperty("ide.build.abis")?.toString()
      val rustAbiEnabled =
        abiProperty.isNullOrBlank() ||
          abiProperty.split(',').map { it.trim() }.contains("arm64-v8a")

      rustAbiEnabled &&
        System.getenv("PATH")
          ?.split(File.pathSeparator)
          ?.any { File(it, "cargo").canExecute() } == true
    }

    doFirst { outputDir.mkdirs() }
    doLast {
      copy {
        from(workingDir.resolve("target/aarch64-linux-android/release/libandroidide_search.so"))
        into(outputDir)
      }
    }
  }

android.sourceSets.getByName("main").jniLibs.srcDir(rustJniLibsDir.get().asFile)

tasks
  .matching { it.name.startsWith("merge") && it.name.endsWith("JniLibFolders") }
  .configureEach { dependsOn(cargoBuildAndroid) }
