package dev.dickey.herdroid.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import dev.dickey.herdroid.HerdroidApp
import dev.dickey.herdroid.backend.AgentRef
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Approve, Deny and Reply from a notification. Not exported: only this app's own PendingIntents reach it. */
class AlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = when (intent.action) {
            AlertIds.ACTION_APPROVE -> AlertAction.Approve
            AlertIds.ACTION_DENY -> AlertAction.Deny
            AlertIds.ACTION_REPLY -> AlertAction.Reply
            else -> return
        }
        val ref = intent.getStringExtra(AlertIds.EXTRA_REF)?.let(AgentRef::decode) ?: return
        val token = AlertIds.tokenOf(intent)
        val title = intent.getStringExtra(AlertIds.EXTRA_TITLE).orEmpty()
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(AlertIds.KEY_REPLY)?.toString().orEmpty()
        val c = (context.applicationContext as HerdroidApp).container
        val pending = goAsync()
        c.scope.launch {
            try {
                // A broadcast gets about ten seconds; past that the notification says it did not finish.
                val outcome = withTimeoutOrNull(9_000) { c.alertActions.perform(action, ref, token, text) }
                val line = when (outcome) {
                    is AlertOutcome.Sent -> AlertText.sent(outcome.action)
                    AlertOutcome.Changed -> AlertText.CHANGED
                    AlertOutcome.NotConnected -> AlertText.NOT_CONNECTED
                    is AlertOutcome.Failed -> outcome.message
                    null -> "No answer yet. It may still go through: open the agent to check."
                }
                // Opened meanwhile: the session on screen has no notification.
                if (c.openSession.ref.value == ref) c.notifier.cleared(ref)
                else when (val f = AlertFollowUp.after(outcome, line, ref, { r -> c.connections.rows.value.firstOrNull { it.ref == r } }, { c.alertEngine.tracker.token(it) })) {
                    is FollowUp.Result -> c.notifier.result(ref, title, f.line)
                    is FollowUp.Repost -> c.notifier.blocked(f.row, f.token, f.note)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
