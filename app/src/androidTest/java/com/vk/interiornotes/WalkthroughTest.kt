package com.vk.interiornotes

import android.util.Log
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Drives the app through its main features while the CI emulator records the screen.
 *
 * Buttons and chips are located through Compose's semantics tree (the same labels a screen reader
 * uses), because the Android accessibility tree does not expose the text of Material buttons.
 * Canvas taps use real touches via UiDevice so the drawing gestures are visible on the video.
 *
 * Each [step] appends "<epochMillis>\t<caption>" to walkthrough_timeline.tsv in the app's private
 * storage. The host script reads it with `run-as` and burns the captions into the video.
 */
@RunWith(AndroidJUnit4::class)
class WalkthroughTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device: UiDevice = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.targetContext
    private val timeline = File(context.filesDir, TIMELINE_NAME)
    private val failures = mutableListOf<String>()

    @Test
    fun recordWalkthrough() {
        timeline.delete()
        pause(2500)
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
            tapDesc("Back")
            pause(1500)
        }

        // ---------- Sketch with measurements ----------
        section("sketch") {
            step("Sketch a wall: tap its corners, then close the shape")
            tap("Sketch")
            tap("Corners")
            listOf(0.2 to 0.3, 0.8 to 0.3, 0.8 to 0.55, 0.2 to 0.55).forEach { (fx, fy) ->
                device.click(px(fx), py(fy))
                pause(700)
            }
            tap("Close shape")
            step("Tap a wall line and type its length")
            tap("Select")
            // The shape bar shifts the canvas up slightly, placing the top orange '+' at y=0.275.
            device.click(px(0.5), py(0.275))
            pause(1200)
            type(0, "3600")
            tap("Save")
            step("Measurements show on the drawing and update the 3D model")
            pause(2000)
            tapDesc("Back")
            // Leave the room screen to return to the project tools (Estimate, Quotation, Sign-off).
            tapDesc("Back")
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
            failures += "$name (${t.message?.take(160)})"
            dumpState("fail_$name")
        }
    }

    /** Saves a screenshot and the UI tree so failures can be diagnosed from the CI artifacts. */
    private fun dumpState(name: String) {
        runCatching {
            File(context.filesDir, "$name.xml").outputStream().use { device.dumpWindowHierarchy(it) }
            device.takeScreenshot(File(context.filesDir, "$name.png"))
            File(context.filesDir, "$name.semantics.txt").writeText(semanticsTree(rule.onRoot(useUnmergedTree = true).fetchSemanticsNode()))
        }.onFailure { Log.e(TAG, "could not dump $name: ${it.message}") }
    }

    /** Plain-text view of Compose's semantics tree: one line per node with its text, description and click support. */
    private fun semanticsTree(root: SemanticsNode): String {
        val out = StringBuilder()
        fun walk(node: SemanticsNode, depth: Int) {
            val texts = node.config.getOrNull(SemanticsProperties.Text)?.joinToString("|") { it.text }
            val descriptions = node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("|")
            val clickable = node.config.contains(SemanticsActions.OnClick)
            out.append("  ".repeat(depth)).append("text=").append(texts)
                .append(" desc=").append(descriptions).append(" click=").append(clickable).append('\n')
            node.children.forEach { walk(it, depth + 1) }
        }
        walk(root, 0)
        return out.toString()
    }

    private fun step(caption: String) {
        timeline.appendText("${System.currentTimeMillis()}\t$caption\n")
        Log.i(TAG, "STEP $caption")
        pause(1500)
    }

    private fun dismissSystemDialogs() {
        for (label in listOf("Close app", "Wait", "While using the app", "Allow")) {
            val o = device.findObject(androidx.test.uiautomator.UiSelector().text(label))
            if (o.exists()) {
                o.click()
                pause(500)
            }
        }
    }

    private fun waitForText(text: String, timeoutMs: Long = 15_000) {
        dismissSystemDialogs()
        runCatching {
            rule.waitUntil(timeoutMs) {
                rule.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
        }.onFailure { throw AssertionError("not on screen: $text", it) }
    }

    private fun tap(text: String) {
        waitForText(text)
        rule.onAllNodesWithText(text, useUnmergedTree = true)[0].performClick()
        settle()
    }

    private fun tapDesc(description: String) {
        dismissSystemDialogs()
        runCatching {
            rule.waitUntil(15_000) {
                rule.onAllNodesWithContentDescription(description, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
        }.onFailure { throw AssertionError("not on screen: $description", it) }
        rule.onAllNodesWithContentDescription(description, useUnmergedTree = true)[0].performClick()
        settle()
    }

    private fun tapScroll(text: String) {
        waitForText(text)
        runCatching { rule.onAllNodesWithText(text, useUnmergedTree = true)[0].performScrollTo() }
        rule.onAllNodesWithText(text, useUnmergedTree = true)[0].performClick()
        settle()
    }

    /** Text field by position (0 = first editable field shown, counting from the top of the topmost screen). */
    private fun type(index: Int, text: String) {
        rule.waitUntil(15_000) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size > index }
        rule.onAllNodes(hasSetTextAction())[index].performTextReplacement(text)
        settle()
    }

    private fun settle() {
        rule.waitForIdle()
        pause(800)
    }

    private fun pressBack() {
        device.pressBack()
        pause(900)
    }

    private fun px(fraction: Double) = (device.displayWidth * fraction).toInt()
    private fun py(fraction: Double) = (device.displayHeight * fraction).toInt()

    private fun pause(ms: Long) = Thread.sleep(ms)

    private companion object {
        const val TAG = "Walkthrough"
        const val TIMELINE_NAME = "walkthrough_timeline.tsv"
    }
}
