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

package com.itsaky.androidide.plugins.tasks

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@CacheableTask
abstract class GradleWrapperGeneratorTask : DefaultTask() {

  @get:OutputDirectory
  abstract val outputDirectory: DirectoryProperty

  @get:InputFiles
  @get:PathSensitive(PathSensitivity.NAME_ONLY)
  abstract val wrapperFiles: ConfigurableFileCollection

  @get:Internal
  abstract val projectDirectory: DirectoryProperty

  @TaskAction
  fun generateGradleWrapperZip() {
    val outputDirectory = this.outputDirectory.get().file("data/common").asFile
    outputDirectory.mkdirs()

    val destFile = outputDirectory.resolve("gradle-wrapper.zip")
    if (destFile.exists()) {
      destFile.delete()
    }

    val projectDir = projectDirectory.get().asFile
    val wrapperDir = projectDir.resolve("gradle/wrapper")
    val entries = linkedMapOf(
      "gradlew" to projectDir.resolve("gradlew"),
      "gradlew.bat" to projectDir.resolve("gradlew.bat"),
      "gradle/wrapper/gradle-wrapper.jar" to wrapperDir.resolve("gradle-wrapper.jar"),
      "gradle/wrapper/gradle-wrapper.properties" to wrapperDir.resolve("gradle-wrapper.properties"),
    )

    ZipOutputStream(destFile.outputStream().buffered()).use { zipOut ->
      entries.forEach { (name, file) ->
        zipOut.putNextEntry(ZipEntry(name))
        file.inputStream().buffered().use { input ->
          input.transferTo(zipOut)
        }
        zipOut.closeEntry()
      }
      zipOut.flush()
    }
  }
}
