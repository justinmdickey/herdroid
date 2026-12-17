package dev.dickey.herdroid.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import dev.dickey.herdroid.HerdroidApp
import dev.dickey.herdroid.backend.AgentRef
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The buttons of a notification. Not exported: only this app's own PendingIntents reach it. */
class AlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ref = intent.getStringExtra(AlertIds.EXTRA_REF)?.let(AgentRef::decode) ?: return
        val token = AlertIds.tokenOf(intent)
        val how = MuteFor.entries.firstOrNull { AlertIds.muteAction(it) == intent.action }
        if (how != null || intent.action == AlertIds.ACTION_MUTE) return mute(context, ref, token, how)
        val action = when (intent.action) {
            AlertIds.ACTION_APPROVE -> AlertAction.Approve
            AlertIds.ACTION_DENY -> AlertAction.Deny
            AlertIds.ACTION_REPLY -> AlertAction.Reply
            AlertIds.ACTION_INTERRUPT -> AlertAction.Interrupt
            AlertIds.ACTION_MARK_READ -> AlertAction.MarkRead
            else -> return
        }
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
                // Opened or muted meanwhile: then it has no notification.
                if (c.openSession.ref.value == ref || c.quiet.first().has(ref, System.currentTimeMillis())) c.notifier.cleared(ref)
                else when (val f = AlertFollowUp.after(outcome, line, ref, { r -> c.connections.rows.value.firstOrNull { it.ref == r } }, { c.alertEngine.tracker.token(it) }, action)) {
                    is FollowUp.Result -> c.notifier.result(ref, title, f.line)
                    is FollowUp.Repost -> c.notifier.blocked(f.row, f.token, f.note)
                    is FollowUp.RepostFinished -> c.notifier.finished(f.row, f.note)
                    FollowUp.Clear -> c.notifier.cleared(ref)
                }
            } finally {
                pending.finish()
            }
        }
    }

    /** Works without a connection. [how] null = ask how long first. The engine takes the alert down once the mute is saved. */
    private fun mute(context: Context, ref: AgentRef, token: BlockToken, how: MuteFor?) {
        val c = (context.applicationContext as HerdroidApp).container
        val pending = goAsync()
        c.scope.launch {
            try {
                val row = c.connections.rows.value.firstOrNull { it.ref == ref }
                when {
                    how != null -> { c.mutes.mute(ref, how); c.notifier.cleared(ref) }
                    row == null -> c.notifier.cleared(ref)
                    // The buttons that come back after a failed mute belong to the prompt that waits now.
                    else -> c.notifier.askMute(row, c.alertEngine.tracker.token(ref) ?: token)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
