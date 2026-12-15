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
import org.junit.Assert.assertNotNull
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

    @Test fun `every button carries the agent and the exact token, and the receiver reads the same token back`() {
        val token = BlockToken(row.agent.turn, 4, row.agent.promptKey.hashCode())
        AlertNotifier(context).blocked(row, token)
        val n = posted()
        assertEquals(listOf("Approve", "Deny", "Reply"), n.actions.map { it.title.toString() })
        for (a in n.actions) {
            val intent = shadowOf(a.actionIntent).savedIntent
            assertEquals(row.ref.encode(), intent.getStringExtra(AlertIds.EXTRA_REF))
            assertEquals(token, AlertIds.tokenOf(intent))
            assertEquals(AlertReceiver::class.java.name, intent.component!!.className)
        }
    }

    @Test fun `a different prompt gets different buttons, the old PendingIntent does not turn into the new token`() {
        val n = AlertNotifier(context)
        val a = BlockToken(7, 1, "5|Overwrite?".hashCode())
        val b = BlockToken(7, 2, "9|Delete?".hashCode())
        n.blocked(row, a)
        val oldIntent = shadowOf(posted().actions[0].actionIntent).savedIntent
        n.blocked(row.copy(agent = row.agent.copy(message = "Delete?", promptKey = "9|Delete?")), b)
        val newIntent = shadowOf(posted().actions[0].actionIntent).savedIntent
        assertEquals(b, AlertIds.tokenOf(newIntent))
        assertEquals("the intent the user may still hold keeps the old token", a, AlertIds.tokenOf(oldIntent))
        assertTrue(a != b)
    }

    @Test fun `a note from a failed tap is shown under the question and the buttons stay`() {
        AlertNotifier(context).blocked(row, BlockToken(7, 1), "Not connected right now.")
        val n = posted()
        assertEquals(3, n.actions.size)
        assertTrue(n.extras.getCharSequence(Notification.EXTRA_TEXT)!!.contains("Not connected"))
        assertNotNull(n.contentIntent)
    }
}
