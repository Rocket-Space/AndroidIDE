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

package com.itsaky.androidide.plugins

import com.itsaky.androidide.build.config.FDroidConfig
import com.itsaky.androidide.build.config.isFDroidBuild
import com.itsaky.androidide.plugins.conf.enabledAbis
import com.itsaky.androidide.plugins.util.DownloadUtils
import org.gradle.api.DefaultTask
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction

class TerminalBootstrapPackagesPlugin : Plugin<Project> {

  companion object {

    private val BOOTSTRAP_PACKAGES = mapOf(
      "aarch64" to "68da03ed270d59cafcd37981b00583c713b42cb440adf03d1bf980f39a55181d",
      "arm" to "f3d9f2da7338bd00b02a8df192bdc22ad431a5eef413cecf4cd78d7a54ffffbf",
      "x86_64" to "6e4e50a206c3384c36f141b2496c1a7c69d30429e4e20268c51a84143530af67"
    )

    private val ABI_TO_BOOTSTRAP_ARCH = mapOf(
      "arm64-v8a" to "aarch64",
      "armeabi-v7a" to "arm",
      "x86_64" to "x86_64"
    )

    private const val BOOTSTRAP_PACKAGES_VERSION = "16.12.2023"

    private const val PACKAGES_DOWNLOAD_URL =
      "https://github.com/AndroidIDEOfficial/terminal-packages/releases/download/bootstrap-%1\$s/bootstrap-%2\$s.zip"
  }

  override fun apply(target: Project) {
    target.run {
      val bootstrapOut = layout.buildDirectory.dir("bootstrap-packages")
      val asmFile = layout.projectDirectory.file("src/main/cpp/termux-bootstrap-zip.S")

      val abis =
        if (isFDroidBuild) setOf(FDroidConfig.fDroidBuildArch!!) else enabledAbis
      val bootstrapArchs = abis.map { arch ->
        ABI_TO_BOOTSTRAP_ARCH[arch]
          ?: throw IllegalArgumentException("Unsupported ABI for terminal bootstrap: $arch")
      }.toSet()

      val prepareBootstrap = tasks.register(
        "prepareTermuxBootstrap",
        PrepareTermuxBootstrapTask::class.java
      ) {
        bootstrapArchitectures.set(bootstrapArchs)
        bootstrapPackagesDir.set(bootstrapOut)
        outputFile.set(asmFile.asFile)
        description = "Downloads the terminal bootstrap packages for the required ABIs."
        group = "build"
      }

      tasks.matching { it.name == "preBuild" || it.name.contains("NdkBuild") }.configureEach {
        dependsOn(prepareBootstrap)
      }
    }
  }

  abstract class PrepareTermuxBootstrapTask : DefaultTask() {

    @get:Input
    abstract val bootstrapArchitectures: SetProperty<String>

    @get:OutputDirectory
    abstract val bootstrapPackagesDir: DirectoryProperty

    @get:Input
    val packagesPath: String
      get() = bootstrapPackagesDir.get().asFile.absolutePath

    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun prepare() {
      val archs = bootstrapArchitectures.get()
      require(archs.isNotEmpty()) {
        "No bootstrap architecture requested. Check the ide.build.abis property."
      }

      val entries = linkedMapOf<String, String>()
      archs.forEach { arch ->
        val checksum = requireNotNull(BOOTSTRAP_PACKAGES[arch]) {
          "No bootstrap package checksum is known for architecture: $arch"
        }

        val file = bootstrapPackagesDir.get().file("bootstrap-$arch.zip").asFile
        DownloadUtils.doDownload(
          file = file,
          remoteUrl = PACKAGES_DOWNLOAD_URL.format(BOOTSTRAP_PACKAGES_VERSION, arch),
          expectedChecksum = checksum,
          logger = logger
        )
        entries[arch] = escapePathOnWindows(file.absolutePath)
      }

      outputFile.get().asFile.apply { parentFile.mkdirs() }.writeText(
        buildString {
          appendLine(".global blob")
          appendLine(".global blob_size")
          appendLine(".section .rodata")
          appendLine("blob:")

          val conditions = mapOf(
            "aarch64" to "__aarch64__",
            "arm" to "__arm__",
            "x86_64" to "__x86_64__"
          )
          var first = true
          entries.forEach { (arch, path) ->
            appendLine(if (first) "#if defined ${conditions[arch]}" else "#elif defined ${conditions[arch]}")
            appendLine("    .incbin \"$path\"")
            first = false
          }
          appendLine("#else")
          appendLine("# error Unsupported arch")
          appendLine("#endif")
          appendLine("1:")
          appendLine("blob_size:")
          appendLine("    .int 1b - blob")
        }
      )
    }

    private fun escapePathOnWindows(path: String): String {
      if (System.getProperty("os.name").lowercase().contains("windows")) {
        return path.replace("\\", "\\\\")
      }

      return path
    }
  }
}
