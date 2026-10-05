package com.rialkhan.app.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T-11 — the decision behind the camera permission button, extracted from Compose so the three
 * states the OS leaves the app in can be held apart. The bug itself was that none of them existed:
 * the screen showed a banner and a disabled shutter, and nothing in the app could ever grant
 * CAMERA, so the scan tab stayed dead.
 */
class CameraPermissionGateTest {

    // ================================================================
    // Which control the state calls for.
    // ================================================================
    @Test
    fun aGrantedCameraNeedsNoControlAtAll() {
        for (rationale in listOf(null, true, false)) {
            assertEquals(
                "a granted camera must not show a permission control, whatever the rationale flag says",
                CameraPermissionAction.None,
                cameraPermissionActionOf(cameraGranted = true, cameraRationaleAvailable = rationale),
            )
        }
    }

    @Test
    fun theFirstVisitAsksRatherThanSendingTheUserToSettings() {
        // A never-asked permission also answers `shouldShowRequestPermissionRationale` with false,
        // and reading that as a permanent denial is what would take a fresh install to the settings
        // page instead of the system dialog PRD.md §4.1 promises.
        assertEquals(
            CameraPermissionAction.Request,
            cameraPermissionActionOf(cameraGranted = false, cameraRationaleAvailable = null),
        )
    }

    @Test
    fun aDenialTheSystemWouldStillAskAboutAsksAgain() {
        assertEquals(
            CameraPermissionAction.Request,
            cameraPermissionActionOf(cameraGranted = false, cameraRationaleAvailable = true),
        )
    }

    @Test
    fun aDenialWithNoRationaleLeftGoesToTheAppSettingsPage() {
        assertEquals(
            "only the app's own settings page can undo a closed permission dialog",
            CameraPermissionAction.OpenSettings,
            cameraPermissionActionOf(cameraGranted = false, cameraRationaleAvailable = false),
        )
    }

    // ================================================================
    // What each of those says on screen.
    // ================================================================
    @Test
    fun theRequestButtonIsTheDialogAndNotAVaguePlea() {
        assertEquals("درخواست اجازه دوربین", cameraPermissionLabelFa(CameraPermissionAction.Request))
        assertTrue(
            "the ask state has to name the system dialog the tap opens",
            cameraPermissionNoticeFa(CameraPermissionAction.Request).contains("سیستم"),
        )
    }

    @Test
    fun theSettingsButtonSaysTheSettingsPageIsWhereItIsGoing() {
        assertTrue(
            cameraPermissionLabelFa(CameraPermissionAction.OpenSettings).contains("تنظیمات"),
        )
        assertTrue(
            cameraPermissionNoticeFa(CameraPermissionAction.OpenSettings).contains("تنظیمات"),
        )
    }

    @Test
    fun theTwoVisibleStatesNeverShareTheirWords() {
        assertTrue(cameraPermissionLabelFa(CameraPermissionAction.Request).isNotEmpty())
        assertTrue(cameraPermissionNoticeFa(CameraPermissionAction.Request).isNotEmpty())
        assertTrue(cameraPermissionLabelFa(CameraPermissionAction.OpenSettings).isNotEmpty())
        assertTrue(cameraPermissionNoticeFa(CameraPermissionAction.OpenSettings).isNotEmpty())
        assertTrue(
            "a request and a settings job cannot be the same button",
            cameraPermissionLabelFa(CameraPermissionAction.Request) !=
                cameraPermissionLabelFa(CameraPermissionAction.OpenSettings),
        )
    }

    @Test
    fun theHiddenStateIsNotALabelWaitingForSomebodyToShowIt() {
        // The gate is never composed for None; a blank here means a permission claim could only ever
        // come from a state that really needs one.
        assertTrue(cameraPermissionLabelFa(CameraPermissionAction.None).isEmpty())
        assertTrue(cameraPermissionNoticeFa(CameraPermissionAction.None).isEmpty())
    }
}
