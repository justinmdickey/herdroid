package dev.dickey.herdroid.ui

import dev.dickey.herdroid.ui.agent.AgentCallbacks
import dev.dickey.herdroid.ui.agent.REPLY_TARGET
import dev.dickey.herdroid.ui.reply.AttachButton
import dev.dickey.herdroid.ui.reply.AttachUi
import dev.dickey.herdroid.ui.reply.ComposerCallbacks
import dev.dickey.herdroid.voice.MicButton
import dev.dickey.herdroid.voice.MicUi

/** The agent screen with the paperclip and the microphone the route puts in its reply box, for screenshots. */
fun withReplyButtons(attach: AttachUi = AttachUi(), mic: MicUi = MicUi(), connected: Boolean = true) = AgentCallbacks(
    reply = ComposerCallbacks(
        attachSlot = { AttachButton(attach, connected, REPLY_TARGET) {} },
        micSlot = { MicButton(mic, connected, target = REPLY_TARGET, onTap = {}) },
        onExpand = {},
    ),
)
