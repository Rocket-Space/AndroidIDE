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

package com.itsaky.androidide.plugins.conf

import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.CommonExtension
import com.android.build.api.variant.AndroidComponentsExtension
import com.android.build.api.variant.FilterConfiguration
import com.android.build.api.variant.GeneratesApk
import com.itsaky.androidide.build.config.BuildConfig
import com.itsaky.androidide.build.config.FDroidConfig
import com.itsaky.androidide.build.config.isFDroidBuild
import com.itsaky.androidide.build.config.projectVersionCode
import com.itsaky.androidide.plugins.NoDesugarPlugin
import com.itsaky.androidide.plugins.util.SdkUtils.getAndroidJar
import org.gradle.api.Project
import org.gradle.api.artifacts.MinimalExternalModuleDependency
import org.gradle.api.provider.Provider
import org.gradle.kotlin.dsl.configure

internal val flavorsAbis = mapOf("armeabi-v7a" to 1, "arm64-v8a" to 2, "x86_64" to 3)

internal val Project.enabledAbis: Set<String>
  get() {
    val prop = findProperty("ide.build.abis")?.toString()?.takeIf { it.isNotBlank() }
      ?: return flavorsAbis.keys.toSet()

    val requested = prop.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    val invalid = requested - flavorsAbis.keys
    if (invalid.isNotEmpty()) {
      throw IllegalArgumentException(
        "Unsupported ABI(s) in ide.build.abis: $invalid. Supported: ${flavorsAbis.keys}"
      )
    }

    return requested
  }

fun Project.configureAndroidModule(
  coreLibDesugDep: Provider<MinimalExternalModuleDependency>
) {
  val isAppModule = plugins.hasPlugin("com.android.application")
  assert(
    isAppModule || plugins.hasPlugin("com.android.library")
  ) {
    "${javaClass.simpleName} can only be applied to Android projects"
  }

  extensions.configure(CommonExtension::class.java) {
    val extension = this
    extension.compileSdk = BuildConfig.compileSdk

    extension.defaultConfig.apply {
      minSdk { version = release(BuildConfig.minSdk) }
      testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    extension.compileOptions.apply {
      sourceCompatibility = BuildConfig.javaVersion
      targetCompatibility = BuildConfig.javaVersion
    }

    configureCoreLibDesugaring(extension, coreLibDesugDep)

    extension.lint.apply { checkDependencies = true }

    extension.packaging.apply {
      resources.apply {
        excludes.addAll(
          arrayOf(
            "META-INF/CHANGES",
            "META-INF/README.md",
          )
        )
        pickFirsts.addAll(
          arrayOf(
            "META-INF/eclipse.inf",
            "META-INF/LICENSE.md",
            "META-INF/AL2.0",
            "META-INF/LGPL2.1",
            "META-INF/INDEX.LIST",
            "about_files/LICENSE-2.0.txt",
            "plugin.xml",
            "plugin.properties",
            "about.mappings",
            "about.properties",
            "about.ini",
            "modeling32.png"
          )
        )
      }
    }

    if (isAppModule) {
      (extension as ApplicationExtension).apply {
        defaultConfig.apply {
          targetSdk { version = release(BuildConfig.targetSdk) }
          multiDexEnabled = true
          versionCode = projectVersionCode
          versionName = rootProject.version.toString()
        }

        packaging.jniLibs.useLegacyPackaging = true

        if (project.plugins.hasPlugin("com.itsaky.androidide.core-app")) {
          splits.abi.apply {
            reset()
            isEnable = true
            isUniversalApk = false
            if (isFDroidBuild) {
              include(FDroidConfig.fDroidBuildArch!!)
            } else {
              include(*enabledAbis.toTypedArray())
            }
          }
        }
      }
    } else {
      extension.defaultConfig.apply {
        ndk {
          abiFilters.clear()
          abiFilters += enabledAbis
        }
      }
    }

    extension.buildTypes.getByName("debug").apply { isMinifyEnabled = false }
    extension.buildTypes.getByName("release").apply {
      isMinifyEnabled = isAppModule
      proguardFiles(
        extension.getDefaultProguardFile("proguard-android-optimize.txt"),
        "proguard-rules.pro"
      )
    }

    extension.buildTypes.register("dev") {
      initWith(extension.buildTypes.getByName("release"))
      isMinifyEnabled = false
    }

    extension.testOptions.unitTests.isIncludeAndroidResources = true

    extension.buildFeatures.viewBinding = true
    extension.buildFeatures.buildConfig = true
  }

  extensions.configure(AndroidComponentsExtension::class.java) {
    val components = this
    val androidJar = components.getAndroidJar(assertExists = true)
    val frameworkStubsJar = findProject(":utilities:framework-stubs")!!.file("libs/android.jar")
      .also { it.parentFile.mkdirs() }

    if (!(frameworkStubsJar.exists() && frameworkStubsJar.isFile)) {
      androidJar.copyTo(frameworkStubsJar)
    }

    if (isAppModule) {
      components.onVariants { variant ->
        (variant as GeneratesApk).outputs.forEach { output ->

          val abi = output.filters
            .firstOrNull { it.filterType == FilterConfiguration.FilterType.ABI }
            ?.identifier

          val verCodeIncr = flavorsAbis[abi]
            ?: throw UnsupportedOperationException("Universal APKs are not supported!")

          output.versionCode.set(100 * projectVersionCode + verCodeIncr)
        }
      }
    }
  }
}

private fun Project.configureCoreLibDesugaring(
  extension: CommonExtension,
  coreLibDesugDep: Provider<MinimalExternalModuleDependency>
) {
  val coreLibDesugaringEnabled = !project.plugins.hasPlugin(NoDesugarPlugin::class.java)

  extension.compileOptions.isCoreLibraryDesugaringEnabled = coreLibDesugaringEnabled

  if (coreLibDesugaringEnabled) {
    project.dependencies.add("coreLibraryDesugaring", coreLibDesugDep)
  }
}
