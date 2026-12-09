// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import java.io.File
import javax.inject.Inject

abstract class BuildAsteriskdTask : DefaultTask() {
    @get:Inject
    abstract val execOperations: ExecOperations

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourceDirectory: DirectoryProperty

    @get:Optional
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val patchDirectory: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @get:Input
    abstract val minSdk: Property<Int>

    @get:Input
    abstract val ndkVersion: Property<String>

    @get:Internal
    abstract val ndkDirectory: DirectoryProperty

    @get:Input
    abstract val targetAbis: ListProperty<String>

    init {
        group = "resources"
        description = "Build the native asteriskd helper."
    }

    @TaskAction
    fun build() {
        val sourceDir = prepareBuildSource(sourceDirectory.get().asFile)
        // The root and its module directories.
        val sources = sourceDir.walkTopDown()
            .onEnter { directory -> directory == sourceDir || (!directory.name.startsWith(".") && directory.name != "build") }
            .filter { file -> file.isFile && file.extension == "c" }
            .sortedBy { file -> file.relativeTo(sourceDir).invariantSeparatorsPath }
            .toList()
        if (sources.isEmpty()) {
            throw GradleException("No asteriskd C sources found in ${sourceDir.absolutePath}")
        }
        val ndkDir = ndkDirectory.get().asFile
        val outputDir = outputDirectory.get().asFile
        outputDir.mkdirs()
        val relativeSources = sources.map { file -> file.relativeTo(sourceDir).invariantSeparatorsPath }
        targetAbis.get().map { abi -> abi.toAsteriskdAbiTarget() }.forEach { target ->
            val output = outputDir.resolve("${target.androidAbi}/libasteriskd.so")
            output.parentFile.mkdirs()
            execOperations.exec {
                workingDir = sourceDir
                commandLine(
                    findNdkClang(ndkDir, target).absolutePath,
                    "-O2",
                    "-flto=full",
                    "-Wall",
                    "-Wextra",
                    "-std=c17",
                    "-fPIE",
                    "-pie",
                    "-I.",
                    "-ldl",
                    "-lz",
                    *relativeSources.toTypedArray(),
                    "-o",
                    output.absolutePath,
                )
            }
            if (!output.exists() || output.length() <= 0) {
                throw GradleException("Failed to build asteriskd: ${output.absolutePath}")
            }
        }
    }

    private fun prepareBuildSource(sourceDir: File): File {
        val patchDir = patchDirectory.orNull?.asFile
        val patches = patchDir
            ?.takeIf { it.isDirectory }
            ?.listFiles()
            .orEmpty()
            .filter { file -> file.isFile && file.extension == "patch" }
            .sortedBy { file -> file.name }
        val additionalSourceDir = patchDir?.resolve("src")?.takeIf { it.isDirectory }
        if (patches.isEmpty() && additionalSourceDir == null) {
            return sourceDir
        }
        val patchedSourceDir = temporaryDir.resolve("patched-source")
        if (patchedSourceDir.exists()) {
            patchedSourceDir.deleteRecursively()
        }
        patchedSourceDir.mkdirs()
        sourceDir.walkTopDown()
            .onEnter { directory -> directory == sourceDir || (!directory.name.startsWith(".") && directory.name != "build") }
            .forEach { entry ->
                if (entry == sourceDir) return@forEach
                val target = patchedSourceDir.resolve(entry.relativeTo(sourceDir))
                if (entry.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile.mkdirs()
                    if (entry.extension == "c" || entry.extension == "h") {
                        val normalized = entry.readText(Charsets.UTF_8).replace("\r\n", "\n")
                        target.writeText(normalized, Charsets.UTF_8)
                    } else {
                        entry.copyTo(target, overwrite = true)
                    }
                }
            }
        if (additionalSourceDir != null) {
            additionalSourceDir.copyRecursively(patchedSourceDir, overwrite = true)
        }
        patches.forEach { patchFile ->
            execOperations.exec {
                workingDir = temporaryDir
                environment("GIT_CEILING_DIRECTORIES", temporaryDir.parentFile.absolutePath)
                commandLine(
                    "git", "-c", "core.autocrlf=false", "apply", "--no-index",
                    "--directory=${patchedSourceDir.name}",
                    patchFile.absolutePath,
                )
            }
        }
        return patchedSourceDir
    }

    private fun findNdkClang(ndkDir: File, target: AsteriskdAbiTarget): File {
        val hostTag = when {
            System.getProperty("os.name").startsWith("Windows", ignoreCase = true) -> "windows-x86_64"
            System.getProperty("os.name").contains("Mac", ignoreCase = true) -> "darwin-x86_64"
            else -> "linux-x86_64"
        }
        val executableName = if (hostTag.startsWith("windows")) {
            "${target.clangTarget}${minSdk.get()}-clang.cmd"
        } else {
            "${target.clangTarget}${minSdk.get()}-clang"
        }
        return ndkDir.resolve("toolchains/llvm/prebuilt/$hostTag/bin/$executableName").also { clang ->
            if (!clang.exists()) {
                throw GradleException("Android NDK clang not found: ${clang.absolutePath}")
            }
        }
    }
}

private enum class AsteriskdAbiTarget(
    val androidAbi: String,
    val clangTarget: String,
) {
    Arm64("arm64-v8a", "aarch64-linux-android"),
    Arm32("armeabi-v7a", "armv7a-linux-androideabi"),
    X86("x86", "i686-linux-android"),
    X64("x86_64", "x86_64-linux-android"),
}

private fun String.toAsteriskdAbiTarget(): AsteriskdAbiTarget {
    return AsteriskdAbiTarget.entries.firstOrNull { target -> target.androidAbi == this }
        ?: throw GradleException("Unsupported asteriskd ABI: $this")
}
