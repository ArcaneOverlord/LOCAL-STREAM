package com.arcane.localstream.testreport

import android.os.Build
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.runner.Description
import org.junit.runner.Result
import org.junit.runner.notification.Failure
import org.junit.runner.notification.RunListener
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** Writes a JUnit-compatible XML report without screenshots or cloud services. */
class JUnitXmlRunListener : RunListener() {
    private data class CaseResult(
        val className: String,
        val name: String,
        val durationSeconds: Double,
        val failureMessage: String? = null,
        val failureType: String? = null,
        val failureTrace: String? = null,
        val skippedReason: String? = null
    )

    private val startedAt = ConcurrentHashMap<Description, Long>()
    private val failures = ConcurrentHashMap<Description, Failure>()
    private val skipped = ConcurrentHashMap<Description, String>()
    private val cases = CopyOnWriteArrayList<CaseResult>()
    @Volatile private var runStartedAt = System.currentTimeMillis()

    override fun testRunStarted(description: Description) {
        runStartedAt = System.currentTimeMillis()
        Log.i(TAG, "TEST_RUN_STARTED total=${description.testCount()}")
    }

    override fun testStarted(description: Description) {
        startedAt[description] = System.nanoTime()
        Log.i(TAG, "TEST_STARTED ${displayName(description)}")
    }

    override fun testFailure(failure: Failure) {
        failures[failure.description] = failure
        Log.e(TAG, "TEST_FAILED ${displayName(failure.description)}: ${failure.message}", failure.exception)
    }

    override fun testAssumptionFailure(failure: Failure) {
        skipped[failure.description] = failure.message ?: "Assumption failed"
        Log.i(TAG, "TEST_SKIPPED ${displayName(failure.description)}: ${failure.message}")
    }

    override fun testIgnored(description: Description) {
        skipped[description] = "Ignored"
        cases.add(CaseResult(className(description), methodName(description), 0.0, skippedReason = "Ignored"))
        Log.i(TAG, "TEST_IGNORED ${displayName(description)}")
    }

    override fun testFinished(description: Description) {
        val elapsed = startedAt.remove(description)?.let { (System.nanoTime() - it).coerceAtLeast(0L) } ?: 0L
        val failure = failures.remove(description)
        val skipReason = skipped.remove(description)
        val trace = failure?.exception?.let(::stackTraceOf)
        cases.add(
            CaseResult(
                className = className(description),
                name = methodName(description),
                durationSeconds = elapsed / 1_000_000_000.0,
                failureMessage = failure?.let { it.message ?: it.exception?.toString() ?: "Test failed" },
                failureType = failure?.exception?.javaClass?.name,
                failureTrace = trace,
                skippedReason = skipReason
            )
        )
        Log.i(TAG, "TEST_FINISHED ${displayName(description)} duration_ms=${elapsed / 1_000_000}")
    }

    override fun testRunFinished(result: Result) {
        val duration = (System.currentTimeMillis() - runStartedAt).coerceAtLeast(0L) / 1000.0
        try {
            val report = buildXml(duration, result)
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val directory = File(context.getExternalFilesDir(null) ?: context.filesDir, "test-reports")
            if (!directory.exists() && !directory.mkdirs()) error("Unable to create app-specific report directory")
            val target = File(directory, REPORT_NAME)
            val temporary = File(directory, "$REPORT_NAME.tmp")
            temporary.writeText(report, Charsets.UTF_8)
            if (target.exists() && !target.delete()) error("Unable to replace previous XML report")
            if (!temporary.renameTo(target)) {
                temporary.copyTo(target, overwrite = true)
                temporary.delete()
            }
            Log.i(TAG, "TEST_REPORT_WRITTEN path=${target.absolutePath} tests=${cases.size} failures=${result.failureCount} ignored=${result.ignoreCount}")
        } catch (error: Exception) {
            Log.e(TAG, "TEST_REPORT_WRITE_FAILED; instrumentation result is unchanged", error)
        }
        Log.i(TAG, "TEST_RUN_FINISHED tests=${result.runCount} failures=${result.failureCount} ignored=${result.ignoreCount} duration_s=$duration")
    }

    private fun buildXml(duration: Double, result: Result): String {
        val failuresCount = result.failureCount
        val skippedCount = cases.count { it.skippedReason != null }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val timestamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US).format(Date(runStartedAt))
        return buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            append("<testsuite name=\"LocalStreamInstrumentation\" tests=\"${cases.size}\" failures=\"$failuresCount\" errors=\"0\" skipped=\"$skippedCount\" time=\"${formatSeconds(duration)}\" timestamp=\"${xml(timestamp)}\">\n")
            append("  <properties>\n")
            property("device", Build.DEVICE)
            property("model", Build.MODEL)
            property("manufacturer", Build.MANUFACTURER)
            property("android.release", Build.VERSION.RELEASE)
            property("android.sdk", Build.VERSION.SDK_INT.toString())
            property("app.package", context.packageName)
            property("app.version", runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "unknown"
            }.getOrDefault("unknown"))
            property("report.format", "JUnit XML")
            property("report.screenshots", "disabled")
            append("  </properties>\n")
            cases.forEach { case ->
                append("  <testcase classname=\"${xml(case.className)}\" name=\"${xml(case.name)}\" time=\"${formatSeconds(case.durationSeconds)}\">")
                when {
                    case.failureMessage != null -> {
                        append("\n    <failure message=\"${xml(case.failureMessage)}\" type=\"${xml(case.failureType ?: "Failure")}\">")
                        append(xml(case.failureTrace ?: case.failureMessage))
                        append("</failure>\n  ")
                    }
                    case.skippedReason != null -> append("\n    <skipped message=\"${xml(case.skippedReason)}\"/>\n  ")
                }
                append("</testcase>\n")
            }
            append("</testsuite>\n")
        }
    }

    private fun StringBuilder.property(name: String, value: String) {
        append("    <property name=\"${xml(name)}\" value=\"${xml(value)}\"/>\n")
    }

    private fun displayName(description: Description): String =
        "${className(description)}#${methodName(description)}"

    private fun className(description: Description): String =
        description.className ?: description.testClass?.name ?: "unknown"

    private fun methodName(description: Description): String =
        description.methodName ?: description.displayName

    private fun stackTraceOf(throwable: Throwable): String {
        val writer = StringWriter()
        throwable.printStackTrace(PrintWriter(writer))
        return writer.toString()
    }

    private fun formatSeconds(value: Double): String = String.format(Locale.US, "%.3f", value)

    /** XML 1.0 escaping and removal of illegal control/surrogate code points. */
    private fun xml(value: String): String {
        val clean = StringBuilder(value.length)
        var index = 0
        while (index < value.length) {
            val codePoint = value.codePointAt(index)
            val legal = codePoint == 0x9 || codePoint == 0xA || codePoint == 0xD ||
                codePoint in 0x20..0xD7FF || codePoint in 0xE000..0xFFFD ||
                codePoint in 0x10000..0x10FFFF
            if (legal) clean.appendCodePoint(codePoint)
            index += Character.charCount(codePoint)
        }
        return clean.toString()
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }

    companion object {
        private const val TAG = "LOCAL_STREAM_TEST"
        private const val REPORT_NAME = "instrumentation-results.xml"
    }
}
