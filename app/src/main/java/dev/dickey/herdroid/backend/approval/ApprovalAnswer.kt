package dev.dickey.herdroid.backend.approval

import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.PromptChanged
import kotlinx.coroutines.delay

private const val CHANGED = "The prompt changed. Check it before answering."

/** Throws [PromptChanged] when the screen now shows another prompt than the one [shown] was made from. */
suspend fun HerdrBackend.expectShown(id: String, shown: Approval?) {
    val key = shown?.screenKey ?: return
    if (PromptDialog.read(readScreen(id, PromptDialog.READ_LINES).text)?.key != key) throw PromptChanged(CHANGED)
}

/**
 * Picks [choice] of the prompt [shown] describes: the arrow keys from the cursor and Enter, or the digit of a menu without a cursor. Nothing
 * is sent unless the screen, read again now, still shows that very prompt with that answer in it.
 */
suspend fun HerdrBackend.choose(id: String, shown: Approval, choice: Choice, settleMs: Long = 600) {
    val now = PromptDialog.read(readScreen(id, PromptDialog.READ_LINES).text)
    val at = now?.choices?.indexOfFirst { it.number == choice.number && it.text == choice.text } ?: -1
    if (now?.menu == null || shown.screenKey == null || now.key != shown.screenKey || at < 0) throw PromptChanged(CHANGED)
    sendKeys(id, now.menu.keysTo(at) ?: listOf(choice.number.toString()))
    delay(settleMs)
    val after = PromptDialog.read(readScreen(id, PromptDialog.READ_LINES).text)
    if (after?.key == now.key) throw PromptChanged("The prompt did not react. Answer it in the terminal.")
}
