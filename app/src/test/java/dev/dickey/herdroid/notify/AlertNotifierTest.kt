package dev.dickey.herdroid.notify

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BlockedKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32])
class AlertNotifierTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val row = AgentRow(Agent("m1", "t1", "docs", state = AgentState.Blocked, kind = BlockedKind.Permission, message = "Overwrite?", turn = 7, promptKey = "5|Overwrite?"), "Box")

    private fun posted(): Notification =
        shadowOf(context.getSystemService(NotificationManager::class.java)).getNotification(AlertIds.notificationId(row.ref))

    @Test fun `a prompt read off the screen offers Approve and Deny only when they are certain, and never Reply`() {
        fun labels(kind: BlockedKind): List<String> {
            AlertNotifier(context).blocked(row.copy(agent = row.agent.copy(inferred = true, kind = kind)), BlockToken(7, 1))
            return posted().actions.orEmpty().map { it.title.toString() }
        }
        assertEquals(listOf("Approve", "Deny", "Mute"), labels(BlockedKind.Permission))
        assertEquals(listOf("Mute"), labels(BlockedKind.Other))
        assertNotNull(posted().contentIntent)
    }

    @Test fun `every button carries the agent and the exact token, and the receiver reads the same token back`() {
        val token = BlockToken(row.agent.turn, 4, row.agent.promptKey.hashCode())
        AlertNotifier(context).blocked(row, token)
        val n = posted()
        assertEquals(listOf("Approve", "Deny", "Mute"), n.actions.map { it.title.toString() })
        for (a in n.actions) {
            val intent = shadowOf(a.actionIntent).savedIntent
            assertEquals(row.ref.encode(), intent.getStringExtra(AlertIds.EXTRA_REF))
            assertEquals(token, AlertIds.tokenOf(intent))
            assertEquals(AlertReceiver::class.java.name, intent.component!!.className)
        }
    }

    @Test fun `a re-posted alert for a different prompt replaces the buttons with the new token`() {
        val n = AlertNotifier(context)
        val b = BlockToken(7, 2, "9|Delete?".hashCode())
        n.blocked(row, BlockToken(7, 1, "5|Overwrite?".hashCode()))
        n.blocked(row.copy(agent = row.agent.copy(message = "Delete?", promptKey = "9|Delete?")), b)
        // same id and request codes with UPDATE_CURRENT: the one live set of buttons is the new prompt's
        for (a in posted().actions) assertEquals(b, AlertIds.tokenOf(shadowOf(a.actionIntent).savedIntent))
    }

    @Test fun `a note from a failed tap is shown under the question and the buttons stay`() {
        AlertNotifier(context).blocked(row, BlockToken(7, 1), "Not connected right now.")
        val n = posted()
        assertEquals(3, n.actions.size)
        assertTrue(n.extras.getCharSequence(Notification.EXTRA_TEXT)!!.contains("Not connected"))
        assertNotNull(n.contentIntent)
    }

    @Test fun `with details off the alert is private and its public version says only that an agent needs you`() {
        AlertNotifier(context, showDetails = { false }).blocked(row, BlockToken(7, 1))
        val n = posted()
        assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
        val pub = n.publicVersion!!
        val text = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT).map { pub.extras.getCharSequence(it).toString() }
        assertEquals(listOf("Herdroid", "An agent needs you"), text)
        assertEquals(0, pub.actions?.size ?: 0)
        assertTrue(n.extras.getCharSequence(Notification.EXTRA_TEXT)!!.contains("Overwrite?"))   // the full text stays for after unlock
    }

    @Test fun `with details on the alert is public and has no separate public version`() {
        AlertNotifier(context).blocked(row, BlockToken(7, 1))
        val n = posted()
        assertEquals(Notification.VISIBILITY_PUBLIC, n.visibility)
        assertNull(n.publicVersion)
    }

    @Test fun `the done alert and the roll-up are private too when details are off`() {
        val nm = AlertNotifier(context, showDetails = { false })
        nm.finished(row)
        assertEquals("An agent finished", posted().publicVersion!!.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        nm.rollUp(RollUp(listOf(row), 1, 0))
        val r = shadowOf(context.getSystemService(NotificationManager::class.java)).getNotification(AlertIds.ROLLUP_NOTIFICATION)
        assertEquals("1 needs you", r.publicVersion!!.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
    }

    @Test fun `the opened alert says what, why and which line, and is filled in only while it is up`() {
        val asks = dev.dickey.herdroid.backend.approval.ApprovalSamples.script()
        val n = AlertNotifier(context, { asks })
        n.update(row, BlockToken(7, 1))
        assertEquals(0, shadowOf(context.getSystemService(NotificationManager::class.java)).size())   // swiped away or never shown: stays gone
        n.blocked(row, BlockToken(7, 1))
        n.update(row, BlockToken(7, 1))
        val big = posted().extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString()
        for (t in listOf(asks.title, asks.reason, "git branch -D sample/tax", "more lines")) assertTrue(t, t in big)
        assertTrue(big.lines().indexOfFirst { it == "git branch -D sample/tax" } < big.lines().indexOfFirst { it.startsWith("git switch") })
        assertFalse(big, "writes" in big)   // it starts at the marked line
        assertTrue(asks.title in posted().extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(listOf("Review", "Deny", "Mute"), posted().actions.map { it.title.toString() })
        val review = shadowOf(posted().actions[0].actionIntent)
        assertTrue(review.isActivityIntent)   // it opens the agent and answers nothing
        assertEquals(row.ref.encode(), review.savedIntent.getStringExtra(AlertIds.EXTRA_REF))
    }

    @Test fun `what is not certain gets no Approve in its alert`() {
        val asks = dev.dickey.herdroid.backend.approval.ApprovalSamples.script().copy(certain = false)
        AlertNotifier(context, { asks }).blocked(row, BlockToken(7, 1))
        assertEquals(listOf("Reply", "Interrupt", "Mute"), posted().actions.map { it.title.toString() })
        assertTrue("May not be the current request" in posted().extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
    }

    @Test fun `a prompt without a plain yes has no Approve in its alert, and details off keeps it all private`() {
        val asks = dev.dickey.herdroid.backend.approval.ApprovalSamples.plan()
        AlertNotifier(context, { asks }, showDetails = { false }).blocked(row, BlockToken(7, 1))
        assertEquals(listOf("Reply", "Interrupt", "Mute"), posted().actions.map { it.title.toString() })
        assertEquals(Notification.VISIBILITY_PRIVATE, posted().visibility)
        assertEquals("An agent needs you", posted().publicVersion!!.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
    }

    private fun labels() = posted().actions.orEmpty().map { it.title.toString() }

    @Test fun `Mute asks how long with three different buttons, without a sound and on the same alert`() {
        val n = AlertNotifier(context)
        n.blocked(row, BlockToken(7, 1)); n.askMute(row, BlockToken(7, 1))
        assertEquals(listOf("1 hour", "8 hours", "Until I unmute"), labels())
        assertEquals(MuteFor.entries.map { AlertIds.muteAction(it) }, posted().actions.map { shadowOf(it.actionIntent).savedIntent.action })
        assertTrue(posted().flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        n.update(row, BlockToken(7, 1))   // a late reading of the prompt does not take the choice away
        assertEquals("1 hour", labels().first())
        n.blocked(row, BlockToken(7, 2))
        assertEquals(listOf("Approve", "Deny", "Mute"), labels())
    }

    @Test fun `what answers an agent needs an unlocked phone, Mute does not`() {
        fun locked() = posted().actions.map { it.isAuthenticationRequired }
        val n = AlertNotifier(context)
        n.blocked(row, BlockToken(7, 1)); assertEquals(listOf(true, true, false), locked())
        n.blocked(row.copy(agent = row.agent.copy(kind = BlockedKind.Question)), BlockToken(7, 2)); assertEquals(listOf(true, true, false), locked())
        n.askMute(row, BlockToken(7, 2)); assertEquals(listOf(false, false, false), locked())
    }

    @Test fun `a finished agent offers Mark read where the mark is shared, and carries its turn`() {
        val done = row.copy(agent = row.agent.copy(state = AgentState.Done, kind = null, seenSync = true))
        AlertNotifier(context).finished(done)
        assertEquals(listOf("Mark read", "Mute"), labels())
        assertEquals(7L, AlertIds.tokenOf(shadowOf(posted().actions[0].actionIntent).savedIntent).turn)
        AlertNotifier(context).finished(done.copy(agent = done.agent.copy(seenSync = false)))
        assertEquals(listOf("Mute"), labels())
    }

    @Test fun `the lengths keep the lock screen rule`() {
        AlertNotifier(context, showDetails = { false }).askMute(row, BlockToken(7, 1))
        assertEquals(Notification.VISIBILITY_PRIVATE, posted().visibility)
        assertEquals("An agent needs you", posted().publicVersion!!.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
    }

    @Test fun `the test alert is on the channel of the real ones, and its settings page is too`() {
        AlertNotifier(context).test()
        val n = shadowOf(context.getSystemService(NotificationManager::class.java)).getNotification(AlertIds.TEST_NOTIFICATION)
        assertEquals(AlertIds.CHANNEL_ALERTS, n.channelId)
        val i = AlertIds.soundSettings(context)
        assertEquals(AlertIds.CHANNEL_ALERTS, i.getStringExtra(android.provider.Settings.EXTRA_CHANNEL_ID))
        assertEquals(context.packageName, i.getStringExtra(android.provider.Settings.EXTRA_APP_PACKAGE))
    }
}
