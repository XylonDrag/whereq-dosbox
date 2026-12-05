package com.whereq.dosbox

/**
 * Whether a cold start opens on the game launcher.
 *
 * The launcher is a view inside the DOSBox activity, not an activity of its
 * own, so nothing in Android shows it for free: the activity has to ask for
 * it. Upstream never does — the launcher only appears from the keyboard's
 * File key or a .zip VIEW intent — so a cold start landed on a bare C:\>
 * prompt with no Play button and no way in. The Dune 2 Sandworm fork opens
 * on the launcher instead.
 *
 * The decision lives in its own file, away from the activity, so the JVM
 * unit test can check it without a device — the same reason
 * [resolveBackAction] lives in BackAction.kt.
 *
 * @param pendingLaunch the game folder a Play / Resume relaunch queued to
 *   auto-run on this boot, or null on an ordinary cold start.
 * @param showPromptOnBoot the one-shot "Exit to prompt" flag: the previous
 *   boot asked for a clean prompt instead of the launcher.
 */
fun shouldShowLauncherOnStart(pendingLaunch: String?, showPromptOnBoot: Boolean): Boolean =
    pendingLaunch == null && !showPromptOnBoot
