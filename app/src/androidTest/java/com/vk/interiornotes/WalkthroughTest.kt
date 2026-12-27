package com.vk.interiornotes

import android.content.Intent
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject
import androidx.test.uiautomator.UiScrollable
import androidx.test.uiautomator.UiSelector
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Drives the app through its main features while the CI emulator records the screen.
 *
 * Each [step] writes "<epochMillis>\t<caption>" to walkthrough_timeline.tsv in the app's private
 * storage. The host script reads it with `run-as` and turns it into burned-in subtitles.
 * Captions must stay plain text (no quotes) because they are shown on the video as-is.
 */
@RunWith(AndroidJUnit4::class)
class WalkthroughTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device: UiDevice = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.targetContext
    private val timeline = File(context.filesDir, TIMELINE_NAME)
    private val failures = mutableListOf<String>()

    @Test
    fun recordWalkthrough() {
        timeline.delete()
        device.pressHome()
        context.startActivity(
            context.packageManager.getLaunchIntentForPackage(PKG)!!
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        pause(2500)
        allowPermissions()
        dumpState("start")

        step("Interior Site Notes: every feature, shown on a real phone")

        // ---------- Setup: one client project with rooms ----------
        section("project") {
            step("Create a project for each client")
            tap("New project")
            step("Enter the client name, who measured it and the owner")
            type(0, "Sharma Residence")
            type(1, "Vk")
            type(2, "Mr Sharma")
            tap("Save")
            tap("Sharma Residence")
            step("Add rooms: pick MBR, Kitchen or Living Room, or type your own")
            tap("Add room")
            tap("Master Bedroom (MBR)")
            tap("Kitchen")
            tap("Add")
            pause(1000)
            tap("Master Bedroom (MBR)")
        }

        // ---------- High value: 3D room designer ----------
        section("3d design") {
            step("3D design: describe furniture in plain words, typed or by voice")
            tap("3D design")
            step("Type what you want and send it")
            type(0, "wardrobe with center bed and full wall loft")
            tapDesc("Send")
            pause(4000)
            step("Each item is placed to scale in the 3D room")
            pause(3000)
            step("Straight view shows the room from the front, like a photo")
            tap("Straight view")
            pause(2500)
            step("Left wall, entrance wall and 3D corner views")
            tap("Left wall")
            pause(2000)
            tap("Entrance wall")
            pause(2000)
            tap("3D corner")
            pause(2500)
            step("Top view: move furniture between walls and drag handles to resize")
            tap("Top view")
            pause(3000)
            step("Back to the 3D view")
            tap("3D view")
            pause(1500)
            pressBack()
        }

        // ---------- Sketch with measurements ----------
        section("sketch") {
            step("Sketch a wall: tap its corners, then close the shape")
            tap("Sketch")
            pause(1500)
            tap("Corners")
            listOf(0.2 to 0.3, 0.8 to 0.3, 0.8 to 0.55, 0.2 to 0.55).forEach { (fx, fy) ->
                device.click(px(fx), py(fy))
                pause(700)
            }
            tap("Close shape")
            pause(1000)
            step("Tap a wall line and type its length")
            tap("Select")
            device.click(px(0.5), py(0.3))
            pause(1200)
            type(0, "3600")
            tap("Save")
            pause(1500)
            step("Measurements show on the drawing and update the 3D model")
            pause(2000)
            pressBack()
        }

        // ---------- High value: estimate and quotation ----------
        section("estimate") {
            step("Estimate: set rates once, totals update for every room")
            tapScroll("Estimate")
            pause(3000)
            pressBack()
            step("Quotation PDF with rate card, GST and payment milestones")
            tapScroll("Quotation PDF")
            pause(3000)
            pressBack()
        }

        // ---------- Remaining features ----------
        section("client extras") {
            step("Client sign-off on the phone")
            tapScroll("Client sign-off")
            pause(2500)
            pressBack()
            step("Site checklist and issue notes")
            tapScroll("Site checklist")
            pause(2500)
            pressBack()
            step("Execution stage: Draft, In progress, Completed")
            tapScroll("Execution stage")
            pause(2500)
            pressBack()
        }

        step("Everything is saved on the phone, with backup and restore")
        pause(3000)

        if (failures.isNotEmpty()) {
            fail("Walkthrough sections failed: ${failures.joinToString("; ")}")
        }
    }

    // ---------- helpers ----------

    /** Runs one part of the walkthrough; a failure is recorded but does not stop the video. */
    private fun section(name: String, block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            Log.e(TAG, "Section '$name' failed: ${t.message}")
            failures += "$name (${t.message?.take(120)})"
            dumpState("fail_$name")
        }
    }

    /** Saves a screenshot and the UI tree so failures can be diagnosed from the CI artifacts. */
    private fun dumpState(name: String) {
        runCatching {
            File(context.filesDir, "$name.xml").outputStream().use { device.dumpWindowHierarchy(it) }
            device.takeScreenshot(File(context.filesDir, "$name.png"))
        }.onFailure { Log.e(TAG, "could not dump $name: ${it.message}") }
    }

    private fun step(caption: String) {
        timeline.appendText("${System.currentTimeMillis()}\t$caption\n")
        Log.i(TAG, "STEP $caption")
        pause(1500)
    }

    private fun tap(text: String, timeoutMs: Long = 15_000) {
        val o = device.findObject(UiSelector().text(text))
        check(o.waitForExists(timeoutMs)) { "not on screen: $text" }
        o.click()
        pause(800)
    }

    private fun tapDesc(description: String, timeoutMs: Long = 15_000) {
        val o = device.findObject(UiSelector().description(description))
        check(o.waitForExists(timeoutMs)) { "not on screen: $description" }
        o.click()
        pause(800)
    }

    private fun tapScroll(text: String) {
        runCatching { UiScrollable(UiSelector().scrollable(true)).scrollIntoView(UiSelector().text(text)) }
        tap(text)
    }

    /** Text field by position on screen (0 = first field from the top). */
    private fun field(index: Int): UiObject {
        val o = device.findObject(UiSelector().className("android.widget.EditText").instance(index))
        check(o.waitForExists(10_000)) { "text field $index not on screen" }
        return o
    }

    private fun type(index: Int, text: String) {
        val f = field(index)
        f.click()
        pause(400)
        f.setText(text)
        pause(600)
    }

    private fun pressBack() {
        device.pressBack()
        pause(900)
    }

    private fun allowPermissions() {
        for (label in listOf("While using the app", "Allow")) {
            val o = device.findObject(UiSelector().text(label))
            if (o.waitForExists(1500)) o.click()
        }
    }

    private fun px(fraction: Double) = (device.displayWidth * fraction).toInt()
    private fun py(fraction: Double) = (device.displayHeight * fraction).toInt()

    private fun pause(ms: Long) = Thread.sleep(ms)

    private companion object {
        const val TAG = "Walkthrough"
        const val PKG = "com.vk.interiornotes"
        const val TIMELINE_NAME = "walkthrough_timeline.tsv"
    }
}
