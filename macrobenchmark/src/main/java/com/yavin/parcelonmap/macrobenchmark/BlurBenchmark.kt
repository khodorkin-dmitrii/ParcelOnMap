package com.yavin.parcelonmap.macrobenchmark

import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class BlurBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()
    @Test fun motion() {
        val args = InstrumentationRegistry.getArguments()
        val scenario = requireNotNull(args.getString("scenario"))
        require(scenario.matches(Regex("(A2|A4|A11|A8|B2|B3|B5|B7|C2|C3|C5|C7|A2_OFFSCREEN)")))
        val duration = args.getString("durationSeconds", "15").toLong().also { require(it in 3..60) }
        val warmup = args.getString("warmupSeconds", "5").toLong().also { require(it in 2..60) }
        val device = androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        fun await(tag: String) = check(device.wait(Until.hasObject(By.res(tag)), 60_000)) { "Missing $tag ($scenario)" }
        fun command(value: String) {
            device.executeShellCommand("am broadcast -a com.yavin.parcelonmap.BLUR_BENCHMARK -p $TARGET --es command $value")
        }
        fun export(name: String): JSONObject {
            command("export")
            val text = device.executeShellCommand("cat /sdcard/Android/data/$TARGET/files/blur-benchmark/session.json")
            val json = JSONObject(text)
            // Let the app create its own media root; shell-created Android/data roots can be
            // owned by shell on API 37 and are unwritable to the instrumentation UID.
            InstrumentationRegistry.getInstrumentation().context.externalMediaDirs
            val folder = File(requireNotNull(args.getString("additionalTestOutputDir")))
            folder.mkdirs(); File(folder, name).writeText(text)
            return json
        }
        var prepared: JSONObject? = null
        var captured: Bundle? = null
        rule.measureRepeated(
            packageName = TARGET, metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Full(), iterations = 1,
            setupBlock = {
                startActivityAndWait(Intent().setClassName(TARGET, "$TARGET.benchmark.BlurBenchmarkActivity")
                    .putExtra("scenario", scenario).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                await("blur_lab_ready")
                val before = export("prepared.json").getJSONObject("effectiveConfig")
                check(before.getBoolean("hardwareAcceleration") && before.getBoolean("ready"))
                check(before.getDouble("samplingMarginDp") == 72.0 && before.getInt("panelCount") == 2)
                check(before.getDouble("panelHeightDp") == 180.0 && before.getDouble("cornerDp") == 24.0)
                check(kotlin.math.abs(before.getDouble("overlayAlpha") - 0.68) < 0.00001)
                check(before.getString("speed") == "Normal" && before.getString("complexity") == "Normal")
                check(before.getString("motion") == if (scenario.startsWith("B")) "Vertical" else "Horizontal")
                check(before.getInt("downsampling") == if (scenario == "B7") 4 else 1)
                if (scenario.startsWith("B")) {
                    check(duration * 100 < 180 * 148 * before.getDouble("density")) { "Trajectory would reach list wrap" }
                }
                if (scenario.startsWith("C")) {
                    check(before.getInt("snapshotHz") == 4 && !before.getBoolean("adaptive"))
                    check(before.getInt("snapshotDownsampling") == if (scenario == "C3") 1 else 4)
                }
                check(before.getString("algorithm") == when (scenario) {
                    "A4" -> "Uniform"; "A11", "A8", "B5", "B7", "C7" -> "Progressive"; else -> "None"
                })
                device.findObject(By.res("blur_lab_start")).click(); await("blur_lab_running")
                SystemClock.sleep(warmup * 1000)
                device.findObject(By.res("blur_lab_stop")).click()
                command("reset"); SystemClock.sleep(1000); await("blur_lab_ready")
                prepared = export("prepared.json")
                check(requireNotNull(prepared).getDouble("motionSeconds") < 0.01)
                command("arm")
            },
            measureBlock = {
                device.findObject(By.res("blur_lab_start")).click(); await("blur_lab_running")
                SystemClock.sleep(duration * 1000)
                device.findObject(By.res("blur_lab_stop")).click()
                val latch = CountDownLatch(1)
                InstrumentationRegistry.getInstrumentation().context.sendOrderedBroadcast(
                    Intent("com.yavin.parcelonmap.BLUR_BENCHMARK").setPackage(TARGET).putExtra("command", "capture"),
                    null, object : BroadcastReceiver() {
                        override fun onReceive(context: Context, intent: Intent) {
                            captured = getResultExtras(false); latch.countDown()
                        }
                    }, Handler(Looper.getMainLooper()), 0, null, null)
                check(latch.await(5, TimeUnit.SECONDS)) { "Snapshot IPC timeout" }
            }
        )
        // Macrobenchmark can stop the target on return. Consume the bounded IPC copy here,
        // outside capture: no target filesystem/JSON export is needed in the measured block.
        val data = requireNotNull(captured) { "Missing measurement IPC" }
        val effective = requireNotNull(prepared).getJSONObject("effectiveConfig")
        effective.put("ready", data.getBoolean("ready")); effective.put("issue", data.getString("issue") ?: JSONObject.NULL)
        for (key in listOf("effectSurface", "bitmapInput", "bitmapProcessed")) effective.put(key, JSONArray(data.getIntArray(key)?.toList()))
        val rows = JSONArray()
        val keys = listOf("requestNs", "callbackNs", "requestCpuNs", "scaleStartNs", "scaleEndNs", "publishedNs", "firstDrawNs")
        repeat(requireNotNull(data.getLongArray("requestNs")).size) { i ->
            rows.put(JSONObject().apply {
                put("id", i); put("success", data.getBooleanArray("success")?.get(i))
                keys.forEach { put(it, requireNotNull(data.getLongArray(it))[i]) }
            })
        }
        val snapshot = JSONObject().apply {
            put("startedNs", data.getLong("startedNs")); put("endedNs", data.getLong("endedNs"))
            put("overflow", data.getInt("overflow")); put("samples", rows)
        }
        val result = JSONObject().put("schemaVersion", 1).put("effectiveConfig", effective)
            .put("motionSeconds", data.getDouble("motionSeconds")).put("snapshot", snapshot)
        File(requireNotNull(args.getString("additionalTestOutputDir")), "session.json").writeText(result.toString())
        check(result.getJSONObject("effectiveConfig").getBoolean("ready"))
    }
    private companion object { const val TARGET = "com.yavin.parcelonmap" }
}
