package com.androidharness.app.tools

import com.androidharness.app.core.ApkReceipt
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.security.MessageDigest

/**
 * Pure APK discovery for [BuildReleaseApkTool]: where a finished Android
 * build leaves its release APK. Kept free of Android so it unit-tests.
 */
object ReleaseApkFinder {
    data class Candidate(val file: File, val sizeBytes: Long, val modifiedAt: Long)

    /**
     * Release APKs a build in [root] can have produced: Gradle's release
     * output folder (single- and multi-module) and the Gradle-less
     * script's `build/<package>.apk`. Debug variants and intermediates
     * are ignored, and the walk stays shallow so a big workspace is not
     * scanned whole.
     */
    fun find(root: File, maxDepth: Int = 5): List<Candidate> {
        if (!root.isDirectory) return emptyList()
        val out = mutableListOf<Candidate>()
        fun walk(dir: File, depth: Int) {
            if (depth > maxDepth || out.size >= 64) return
            val children = dir.listFiles() ?: return
            for (child in children) {
                when {
                    child.isFile && child.name.endsWith(".apk", ignoreCase = true) -> {
                        val name = child.name.lowercase()
                        // An unsigned APK cannot be installed, so it never counts as the release.
                        val signed = !name.contains("unsigned")
                        val inReleaseDir = child.parentFile?.name?.equals("release", ignoreCase = true) == true
                        val inBuildRoot = child.parentFile?.name?.equals("build", ignoreCase = true) == true
                        if (signed && (inReleaseDir || inBuildRoot)) {
                            out += Candidate(child, child.length(), child.lastModified())
                        }
                    }
                    child.isDirectory -> {
                        // .git and dependency caches never hold the app's release APK.
                        if (child.name !in SKIP_DIRS) walk(child, depth + 1)
                    }
                }
            }
        }
        walk(root, 0)
        return out.sortedByDescending { it.modifiedAt }
    }

    /** The APK this build just produced: newest file at or after [sinceMs] (small clock slack included). */
    fun freshest(candidates: List<Candidate>, sinceMs: Long): Candidate? =
        candidates.filter { it.modifiedAt >= sinceMs - SLOP_MS && it.sizeBytes > 0 }
            .maxByOrNull { it.modifiedAt }

    private const val SLOP_MS = 5_000L
    private val SKIP_DIRS = setOf(".git", "node_modules", ".gradle", ".harness")
}

internal fun sha256Hex(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(8192)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

/**
 * Builds the workspace's Android app as a RELEASE and hands back a receipt
 * the chat turns into a download card. This is the finish line for
 * "make me an app/a game": the system prompt sends the agent here after the
 * code builds, so the user gets a fresh release APK in chat instead of only
 * a web preview. Routes: Gradle (`./gradlew assembleRelease`) when the
 * project ships a wrapper, otherwise the android-build skill's
 * `build-apk.sh` when one is present in the workspace.
 */
class BuildReleaseApkTool(
    private val processBuilder: (String) -> ProcessBuilder,
) : Tool {
    override val name = NAME
    override val description =
        "Build this workspace's Android app as a RELEASE APK and return a receipt with the fresh file's path, size and SHA-256; the chat shows the user a download card for it. " +
            "Use this as the finish line whenever you built an app or a game for the user: build all the code first, fix errors, then call build_release_apk once. " +
            "Gradle projects build with assembleRelease; Gradle-less projects need the android-build skill's build-apk.sh in the workspace (run android_sdk_install first if the toolchain is missing). " +
            "The build must produce a NEW apk during this call — an old file left by an earlier build is refused. Mention the download card and the APK name in your final answer; never claim a download exists unless this tool succeeded."
    override val parametersSchema = Schema.obj(
        mapOf(
            "notes" to Schema.string("Optional: one short line on what this release contains, shown to the user after the build."),
        ),
    )
    override val isReadOnly = false

    override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
        val root = workspaceRoot(ctx) ?: return ToolResult(
            false,
            "build_release_apk needs a local workspace folder. This chat's workspace has no folder on this phone (SSH or picker-only), so there is nothing to build here.",
        )
        val route = buildRoute(root) ?: return ToolResult(
            false,
            "No Android build route found in ${root.name}: no gradlew and no build-apk.sh. " +
                "For a Gradle project keep its wrapper at the workspace root. For a plain Java project, copy the android-build skill's scripts/build-apk.sh into the workspace (or run android_sdk_install and rebuild with the skill), then call build_release_apk again.",
        )
        val startedAt = System.currentTimeMillis()
        val (exit, output) = runShell(root, route.command, timeoutSeconds = BUILD_TIMEOUT_SECONDS)
        if (exit != 0) {
            return ToolResult(false, "`${route.command}` failed with exit code $exit.\n${output.takeLast(6_000)}")
        }
        val candidate = ReleaseApkFinder.freshest(ReleaseApkFinder.find(root), startedAt)
            ?: return ToolResult(
                false,
                "`${route.command}` reported success but produced no new release APK under ${root.name} (checked the release output folders and the build folder). " +
                    "Check the project's build output path, then run the build again or fix the output location.",
            )
        val apk = candidate.file
        val receipt = ApkReceipt(
            path = apk.absolutePath,
            fileName = apk.name,
            sizeBytes = candidate.sizeBytes,
            sha256 = runCatching { sha256Hex(apk) }.getOrDefault(""),
            builtAt = candidate.modifiedAt,
            buildType = route.buildType,
        )
        val relative = runCatching { apk.relativeTo(root).path.replace('\\', '/') }.getOrDefault(apk.name)
        val notes = args["notes"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        return ToolResult(
            true,
            buildString {
                append("Release APK built (${route.buildType}): $relative")
                append(" (${formatBytes(receipt.sizeBytes)}")
                if (receipt.sha256.isNotBlank()) append(", SHA-256 ${receipt.sha256.take(16)}…")
                append(").")
                if (notes.isNotBlank()) append(' ').append(notes)
                append(" Tell the user their download is the card under this step; give the file name and size in your final answer.")
            },
            apk = receipt,
        )
    }

    private data class Route(val command: String, val buildType: String)

    private fun buildRoute(root: File): Route? {
        if (File(root, "gradlew").isFile) return Route("./gradlew assembleRelease --no-daemon", "release (Gradle assembleRelease)")
        findBuildScript(root)?.let { script ->
            val relative = script.relativeTo(root).path.replace('\\', '/')
            return Route("sh $relative", "release (build-apk.sh)")
        }
        return null
    }

    /** The Gradle-less build script the android-build skill ships, wherever the workspace kept it. */
    private fun findBuildScript(root: File): File? {
        val direct = File(root, "build-apk.sh")
        if (direct.isFile) return direct
        var found: File? = null
        fun walk(dir: File, depth: Int) {
            if (found != null || depth > 4) return
            dir.listFiles()?.forEach { child ->
                if (found != null) return
                if (child.isFile && child.name == "build-apk.sh") found = child
                else if (child.isDirectory && child.name !in setOf(".git", "node_modules", "build", ".gradle", ".harness")) walk(child, depth + 1)
            }
        }
        walk(root, 0)
        return found
    }

    private fun workspaceRoot(ctx: ToolContext): File? {
        val fs = (ctx.workspace as? com.androidharness.app.workspace.ChatWorkspaceFs)?.primary?.fs ?: ctx.workspace
        return fs.shellRoot
    }

    private suspend fun runShell(dir: File, command: String, timeoutSeconds: Int): Pair<Int, String> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val process = try {
                processBuilder(command).directory(dir).redirectErrorStream(true).start()
            } catch (e: Exception) {
                return@withContext -1 to "Could not start `$command`: ${e.message}"
            }
            try {
                process.outputStream.close()
            } catch (_: Exception) {
            }
            val output = StringBuilder()
            val reader = Thread {
                runCatching {
                    process.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach { line ->
                            synchronized(output) {
                                if (output.length < OUTPUT_CAP) output.append(line).append('\n')
                            }
                        }
                    }
                }
            }.apply { isDaemon = true; start() }
            val done = kotlinx.coroutines.runInterruptible {
                process.waitFor(timeoutSeconds.toLong(), java.util.concurrent.TimeUnit.SECONDS)
            }
            if (!done) {
                process.destroyForcibly()
                return@withContext -1 to "Build timed out after $timeoutSeconds seconds.\n${synchronized(output) { output.toString() }.takeLast(4_000)}"
            }
            reader.join(1_000)
            process.exitValue() to synchronized(output) { output.toString() }.trim()
        }

    companion object {
        const val NAME = "build_release_apk"
        private const val BUILD_TIMEOUT_SECONDS = 1_800
        private const val OUTPUT_CAP = 200_000

        fun formatBytes(bytes: Long): String = when {
            bytes >= 1024L * 1024 * 1024 -> "%.1f GB".format(bytes / (1024.0 * 1024 * 1024))
            bytes >= 1024L * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024))
            bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
            else -> "$bytes B"
        }

        /** Whether [output] is this tool's receipt line, for card subtitles that need the APK size. */
        fun receiptSize(output: String): String? =
            Regex("\\((\\d+(?:\\.\\d+)? (?:B|KB|MB|GB))").find(output)?.groupValues?.get(1)
    }
}
