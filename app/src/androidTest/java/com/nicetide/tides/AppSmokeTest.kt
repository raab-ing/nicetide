package com.nicetide.tides

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nicetide.tides.ui.MainActivity
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-device smoke test — exercises the real MainActivity end to end.
 * Anchors are the nav labels, the header gear, and the error/loader
 * surfaces, so the suite passes with or without network: the contract
 * is "navigation and chrome always render", not "data arrived".
 *
 * Motion is switched off before launch — the ambient infinite loops
 * (loader, curve shimmer) freeze exactly as they do for reduced-motion
 * users, which also lets the idling registry settle between assertions.
 */
@RunWith(AndroidJUnit4::class)
class AppSmokeTest {

    @get:Rule
    val rule = createComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun calmMotion() {
        InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("nicetide", Context.MODE_PRIVATE)
            .edit()
            .putString("motion", "off")
            // past-first-run by default — the picker banner is exercised
            // by its own test which clears this flag
            .putBoolean("loc_picked", true)
            .commit()
    }

    @org.junit.After
    fun teardown() { scenario?.close() }

    private fun launch() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        // Compose needs a beat to mount the first frame — waitUntil polls
        // the semantics tree each frame, idleness not required
        rule.waitUntil(30_000) {
            rule.onAllNodesWithText("Today").fetchSemanticsNodes()
                .isNotEmpty()
        }
    }

    private fun navLabel(label: String) = rule.onNodeWithText(label)

    @Test
    fun bottomNavRendersAllSixTabs() {
        launch()
        for (label in listOf("Today", "Charts", "Forecast", "Live",
            "Tables", "Solunar"))
            navLabel(label).assertIsDisplayed()
    }

    @Test
    fun everyTabNavigatesWithoutCrash() {
        launch()
        for (label in listOf("Charts", "Forecast", "Live", "Tables",
            "Solunar", "Today")) {
            navLabel(label).performClick()
            // assertExists — the nav bar must still be in the tree after
            // every hop; a crash or blank frame drops it
            rule.waitUntil(15_000) {
                rule.onAllNodesWithText(label).fetchSemanticsNodes()
                    .isNotEmpty()
            }
        }
    }

    @Test
    fun settingsOpensFromHeader() {
        launch()
        rule.onNodeWithContentDescription("Settings").performClick()
        // settings' About section is static — renders without network.
        // Rows live in a LazyColumn, so existence (not on-screen display)
        // is the assertion; a scroll check would be stricter but slower.
        rule.waitUntil(15_000) {
            rule.onAllNodesWithText("Data sources")
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Data sources").assertExists()
        rule.onNodeWithText("Disclaimer").assertExists()
        rule.onNodeWithText("NiceTide 1.1").assertExists()
    }

    @Test
    fun firstRunShowsLocationPicker() {
        // wipe the flag AFTER @Before set it — simulates a fresh install;
        // the app must open the picker rather than silently load Peñasco
        InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("nicetide", Context.MODE_PRIVATE)
            .edit().remove("loc_picked").commit()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitUntil(20_000) {
            rule.onAllNodesWithText("Pick your coast")
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Pick your coast").assertExists()
        rule.onNodeWithText("Search locations").assertExists()
    }

    @Test
    fun todayShowsContentOrHonestFailure() {
        launch()
        // with network: header shows "Updated …" provenance; offline:
        // the error panel with Retry. Either is a correct terminal
        // state — what's forbidden is the loader spinning forever.
        rule.waitUntil(60_000) {
            rule.onAllNodesWithText("Couldn't load tides")
                .fetchSemanticsNodes().isNotEmpty() ||
            rule.onAllNodes(hasText("Updated", substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }
        if (rule.onAllNodesWithText("Couldn't load tides")
                .fetchSemanticsNodes().isNotEmpty()) {
            rule.onNodeWithText("Retry").assertExists()
        }
    }
}
