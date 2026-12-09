package com.localtruco.app

import androidx.compose.ui.window.ComposeUIViewController
import platform.Foundation.NSProcessInfo

/**
 * [TRUCO_START] is the same development shortcut as on desktop ("preview:4", "practice:2", "setup"...),
 * e.g. `SIMCTL_CHILD_TRUCO_START=practice:4 xcrun simctl launch booted com.localtruco.app`.
 */
fun MainViewController() = ComposeUIViewController {
    App(devStart = NSProcessInfo.processInfo.environment["TRUCO_START"] as? String)
}
