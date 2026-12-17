package dev.dickey.herdroid.backend.approval

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.InferredPrompt
import dev.dickey.herdroid.backend.PromptChanged
import dev.dickey.herdroid.backend.answer
import kotlinx.coroutines.delay

private const val CHANGED = "The prompt changed. Check it before answering."

/** Throws [PromptChanged] when the screen now shows another prompt than the one [shown] was made from, or one where [shown] knew of none. */
suspend fun HerdrBackend.expectShown(id: String, shown: Approval) {
    if (PromptDialog.read(readScreen(id, PromptDialog.READ_LINES).text)?.key != shown.screenKey) throw PromptChanged(CHANGED)
}

/**
 * Approve ([yes]) or Deny for [agent], with the very answer that was read with the prompt in [shown]: one reading decides what is drawn and
 * what is pressed. [shown] null = nothing was ever read, so the backend's own guards alone. A status that was read off the screen is
 * checked once more the way it was read ([InferredPrompt]).
 */
suspend fun HerdrBackend.answerShown(id: String, agent: Agent?, shown: Approval?, yes: Boolean, settleMs: Long = 600) {
    val choice = if (yes) shown?.yes else shown?.no
    if (shown != null && choice != null) {
        if (agent?.inferred == true && !InferredPrompt.same(agent, readScreen(id).text)) throw PromptChanged(CHANGED)
        return choose(id, shown, choice, settleMs, back = !yes)
    }
    if (shown != null) expectShown(id, shown)
    if (agent != null) answer(agent, yes) else if (yes) approve(id) else deny(id)
}

/**
 * Picks [choice] of the prompt [shown] describes: the arrow keys from the cursor and Enter, or the digit of a menu without a cursor. Nothing
 * is sent unless the screen, read again now, still shows that very prompt with that answer in it. [back] = it is the no, for which Esc does where there is no cursor.
 */
suspend fun HerdrBackend.choose(id: String, shown: Approval, choice: Choice, settleMs: Long = 600, back: Boolean = false) {
    val now = PromptDialog.read(readScreen(id, PromptDialog.READ_LINES).text)
    val at = now?.choices?.indexOfFirst { it.number == choice.number && it.text == choice.text } ?: -1
    if (now?.menu == null || shown.screenKey == null || now.key != shown.screenKey || at < 0) throw PromptChanged(CHANGED)
    sendKeys(id, now.menu.keysTo(at) ?: listOf(if (back) "esc" else choice.number.toString()))
    delay(settleMs)
    val after = PromptDialog.read(readScreen(id, PromptDialog.READ_LINES).text)
    if (after?.key == now.key) throw PromptChanged("The prompt did not react. Answer it in the terminal.")
}
