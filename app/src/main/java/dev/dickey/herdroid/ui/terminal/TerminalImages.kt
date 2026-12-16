package dev.dickey.herdroid.ui.terminal

import org.connectbot.terminal.InlineImageLimits
import org.connectbot.terminal.InlineImages

/**
 * Pictures a program draws in the terminal (Claude Code uses Kitty graphics). The terminal view draws them; this only decides whether
 * to accept them and how much memory a phone may spend. Over the limits an image is ignored, never a crash.
 */
object TerminalImages {
    val LIMITS = InlineImageLimits(
        encodedBytes = 12 * 1024 * 1024, decodedBytes = 24 * 1024 * 1024, transferBytes = 4 * 1024 * 1024, uploadBytes = 12 * 1024 * 1024,
        maxDimension = 8192, maxPixels = 8 * 1024 * 1024, maxImages = 128, maxPlacements = 512, maxFrames = 256,
    )

    fun policy(on: Boolean): InlineImages = if (on) InlineImages.On(LIMITS) else InlineImages.Off
}
