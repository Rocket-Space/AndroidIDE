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
import com.itsaky.androidide.build.config.FDroidConfig
import com.itsaky.androidide.build.config.publishingVersion
import com.itsaky.androidide.plugins.AndroidIDEPlugin
import com.itsaky.androidide.plugins.conf.configureAndroidModule
import com.itsaky.androidide.plugins.conf.configureJavaModule
import com.itsaky.androidide.plugins.conf.configureMavenPublish
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
  id("build-logic.root-project")
  alias(libs.plugins.android.application) apply false
  alias(libs.plugins.android.library) apply false
  alias(libs.plugins.kotlin.jvm) apply false
  alias(libs.plugins.maven.publish) apply false
  alias(libs.plugins.gradle.publish) apply false
  alias(libs.plugins.protobuf) apply false
  alias(libs.plugins.benchmark) apply false
  alias(libs.plugins.navigation.safeargs) apply false
  id("com.android.legacy-kapt") version libs.versions.agp.asProvider() apply false
}

// Root project has 'com.itsaky.androidide' as the group ID
project.group = BuildConfig.packageName

subprojects {
  if (project != rootProject) {
    var group = project.parent!!.group
    if (project.parent != rootProject) {
      group = "${group}.${project.parent!!.name}"
    }
    project.group = group
  }

  // Always load the F-Droid config
  FDroidConfig.load(project)

  afterEvaluate {
    apply { plugin(AndroidIDEPlugin::class.java) }
  }

  project.version = rootProject.version

  configurations.configureEach {
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-android-extensions-runtime")
  }

  plugins.withId("com.android.application") {
    configureAndroidModule(libs.androidx.libDesugaring)
  }
  plugins.withId("com.android.library") {
    configureAndroidModule(libs.androidx.libDesugaring)
  }
  plugins.withId("java-library") { configureJavaModule() }
  plugins.withId("java-gradle-plugin") { configureJavaModule() }
  plugins.withId("com.vanniktech.maven.publish.base") { configureMavenPublish() }

  plugins.withId("com.gradle.plugin-publish") {
    configure<GradlePluginDevelopmentExtension> {
      version = project.publishingVersion
    }
  }

  tasks.withType<KotlinCompile>().configureEach {
    compilerOptions {
      jvmTarget.set(JvmTarget.fromTarget(BuildConfig.javaVersion.toString()))
    }
  }
}

tasks.register<Delete>("clean") { delete(rootProject.layout.buildDirectory) }

allprojects {
  buildscript {
    configurations.all {
      resolutionStrategy {
        force(
          "org.ow2.asm:asm:9.9",
          "org.ow2.asm:asm-tree:9.9",
          "org.ow2.asm:asm-commons:9.9",
          "org.ow2.asm:asm-analysis:9.9",
          "org.ow2.asm:asm-util:9.9"
        )
      }
    }
  }
}

tasks.register("diagnoseAsm") {
  doLast {
    fun scan(start: ClassLoader?, label: String) {
      var loader = start
      var depth = 0
      while (loader != null && depth < 10) {
        val urls = (loader as? java.net.URLClassLoader)?.urLs?.map { java.io.File(it.toURI()) } ?: emptyList()
        println("$label LOADER[$depth] ${loader.javaClass.name} urls=${urls.size}")
        if (urls.size in 1..40) {
          urls.forEach { println("   $label url: ${it.name}") }
        }
        urls.forEachIndexed { index, file ->
          if (!file.name.endsWith(".jar")) return@forEachIndexed
          val hasAsm = try {
            java.util.zip.ZipFile(file).use { it.getEntry("org/objectweb/asm/ClassVisitor.class") != null }
          } catch (err: Throwable) {
            false
          }
          if (hasAsm) {
            println("  $label ASM[$index] ${file.name}")
            urls.subList((index - 2).coerceAtLeast(0), (index + 3).coerceAtMost(urls.size))
              .forEach { println("     $label vecino: ${it.name}") }
          }
        }
        loader = loader.parent
        depth++
      }
    }

    scan(javaClass.classLoader, "diag")
    findProject(":core:actions")?.tasks?.findByName("parseDebugLocalResources")?.let {
      scan(it.javaClass.classLoader, "parse")
    }
  }
}
