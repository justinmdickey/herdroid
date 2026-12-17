package dev.dickey.herdroid.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import dev.dickey.herdroid.MainActivity
import dev.dickey.herdroid.R
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.approval.Approval

/** Ids and extras shared by the notifier, the receiver and the activity. Every intent here is explicit and every component not exported. */
object AlertIds {
    const val CHANNEL_ALERTS = "alerts"
    const val CHANNEL_WATCH = "watch"
    const val WATCH_NOTIFICATION = 1
    const val ROLLUP_NOTIFICATION = 2
    const val TEST_NOTIFICATION = 3
    const val GROUP = "dev.dickey.herdroid.NEEDS_YOU"
    const val EXTRA_REF = "dev.dickey.herdroid.REF"
    const val EXTRA_TURN = "dev.dickey.herdroid.TURN"
    const val EXTRA_EPISODE = "dev.dickey.herdroid.EPISODE"
    const val EXTRA_PROMPT = "dev.dickey.herdroid.PROMPT"
    const val EXTRA_TITLE = "dev.dickey.herdroid.TITLE"
    const val KEY_REPLY = "reply"
    const val ACTION_APPROVE = "dev.dickey.herdroid.action.APPROVE"
    const val ACTION_DENY = "dev.dickey.herdroid.action.DENY"
    const val ACTION_REPLY = "dev.dickey.herdroid.action.REPLY"
    const val ACTION_INTERRUPT = "dev.dickey.herdroid.action.INTERRUPT"
    const val ACTION_MARK_READ = "dev.dickey.herdroid.action.MARK_READ"
    const val ACTION_MUTE = "dev.dickey.herdroid.action.MUTE"

    /** One action per length: two intents that differ only in their extras would be one PendingIntent. */
    fun muteAction(how: MuteFor) = ACTION_MUTE + "_" + how.name

    /** The token an action intent carries (the notifier writes it, the receiver reads it back). */
    fun tokenOf(intent: Intent) = BlockToken(intent.getLongExtra(EXTRA_TURN, -1), intent.getIntExtra(EXTRA_EPISODE, -1), intent.getIntExtra(EXTRA_PROMPT, 0))

    /** Stable per agent, well away from the fixed ids. */
    fun notificationId(ref: AgentRef): Int = 1000 + (ref.encode().hashCode() and 0x3fffff)

    /** Android's own page for the sound, vibration and importance of the alerts. */
    fun soundSettings(context: Context): Intent = Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
        .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, CHANNEL_ALERTS)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun channels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL_ALERTS, "Agent alerts", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "An agent is waiting for you"
        })
        nm.createNotificationChannel(NotificationChannel(CHANNEL_WATCH, "Connection", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Shows that Herdroid is watching your machines"
            setShowBadge(false)
        })
    }
}

/** Marks an alert that still waits for an answer, unlike one that says what a tap did. */
private const val WAITING = "herdroid.waiting"

/** The notification manager end of [AlertSink]: builds the alert, its buttons ([AlertText.buttons]) and the tap. */
class AlertNotifier(private val context: Context, private val asks: (AgentRef) -> Approval? = { null }, private val showDetails: () -> Boolean = { true }) : AlertSink {
    private val nm = context.getSystemService(NotificationManager::class.java)

    private fun allowed(): Boolean = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun post(id: Int, n: Notification) { if (allowed()) { AlertIds.channels(context); runCatching { nm.notify(id, n) } } }

    private fun open(ref: AgentRef, id: Int): PendingIntent =
        PendingIntent.getActivity(
            context, id * 4,
            Intent(context, MainActivity::class.java).putExtra(AlertIds.EXTRA_REF, ref.encode()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /**
     * The lock-screen privacy setting: with details off the notification is private and its public version says only [generic], so
     * nothing of the agent's name, machine, question or output shows on a locked phone. The full text appears after unlock.
     */
    private fun NotificationCompat.Builder.privacy(generic: String): NotificationCompat.Builder {
        if (showDetails()) return setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        val pub = NotificationCompat.Builder(context, AlertIds.CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notify).setContentTitle("Herdroid").setContentText(generic).build()
        return setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(pub)
    }

    private fun base(ref: AgentRef, id: Int, title: String, text: String, generic: String = AlertText.PUBLIC_NEEDS_YOU): NotificationCompat.Builder =
        NotificationCompat.Builder(context, AlertIds.CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open(ref, id))
            .setGroup(AlertIds.GROUP)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .privacy(generic)

    private fun receiver(action: String, ref: AgentRef, token: BlockToken, title: String, code: Int, mutable: Boolean): PendingIntent =
        PendingIntent.getBroadcast(
            context, code,
            Intent(context, AlertReceiver::class.java).setAction(action)
                .putExtra(AlertIds.EXTRA_REF, ref.encode()).putExtra(AlertIds.EXTRA_TURN, token.turn).putExtra(AlertIds.EXTRA_EPISODE, token.episode).putExtra(AlertIds.EXTRA_PROMPT, token.prompt)
                .putExtra(AlertIds.EXTRA_TITLE, title),
            PendingIntent.FLAG_UPDATE_CURRENT or (if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE),
        )

    override fun blocked(row: AgentRow, token: BlockToken) = blocked(row, token, "")

    /** [note] (why the last tap did nothing) is added under the question. */
    fun blocked(row: AgentRow, token: BlockToken, note: String) {
        val ref = row.ref
        val id = AlertIds.notificationId(ref)
        val title = AlertText.title(row)
        val a = asks(ref)
        val named = ApprovalAlerts.name(row, a)
        fun noted(t: String) = if (note.isBlank()) t else t + "\n" + note
        val b = base(ref, id, title, noted(AlertText.body(named))).setPriority(NotificationCompat.PRIORITY_HIGH)
        b.addExtras(android.os.Bundle().apply { putBoolean(WAITING, true) })
        if (a != null) b.setStyle(NotificationCompat.BigTextStyle().bigText(noted(AlertText.expanded(named, a))))
        addButtons(b, AlertText.buttons(row, a), ref, token, title, id)
        post(id, b.build())
    }

    /** Fills in an alert that is still up. One that was swiped away, or that already says what a tap did, stays as it is. */
    fun update(row: AgentRow, token: BlockToken) {
        val up = nm.activeNotifications.firstOrNull { it.id == AlertIds.notificationId(row.ref) } ?: return
        if (!up.notification.extras.getBoolean(WAITING)) return
        blocked(row, token)
    }

    private fun addButtons(b: NotificationCompat.Builder, buttons: List<AlertButton>, ref: AgentRef, token: BlockToken, title: String, id: Int) {
        for (k in buttons) b.addAction(
            when (k) {
                AlertButton.Approve -> button(k.label, receiver(AlertIds.ACTION_APPROVE, ref, token, title, id * 4 + 1, mutable = false))
                AlertButton.Review -> button(k.label, open(ref, id))
                AlertButton.Deny -> button(k.label, receiver(AlertIds.ACTION_DENY, ref, token, title, id * 4 + 2, mutable = false))
                AlertButton.Reply -> button(k.label, receiver(AlertIds.ACTION_REPLY, ref, token, title, id * 4 + 3, mutable = true))
                    .addRemoteInput(RemoteInput.Builder(AlertIds.KEY_REPLY).setLabel("Reply").build())
                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                AlertButton.Interrupt -> button(k.label, receiver(AlertIds.ACTION_INTERRUPT, ref, token, title, id * 4, mutable = false))
                AlertButton.MarkRead -> button(k.label, receiver(AlertIds.ACTION_MARK_READ, ref, token, title, id * 4, mutable = false))
                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                AlertButton.Mute -> button(k.label, receiver(AlertIds.ACTION_MUTE, ref, token, title, id * 4, mutable = false), unlock = false)
                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MUTE)
            }.build(),
        )
    }

    /** [unlock] = only on an unlocked phone. Such a button closes the notification shade, so Mute, which sends nothing and asks how long next, goes without. */
    private fun button(label: String, pi: PendingIntent, unlock: Boolean = true) = NotificationCompat.Action.Builder(0, label, pi).setAuthenticationRequired(unlock)

    /** Mute was tapped: the same alert, silently, with the lengths as its buttons. The next prompt brings the usual buttons back. */
    fun askMute(row: AgentRow, token: BlockToken) {
        val ref = row.ref
        val id = AlertIds.notificationId(ref)
        val title = AlertText.title(row)
        val done = row.agent.state == AgentState.Done
        val body = if (done) AlertText.finishedBody(row) else AlertText.body(ApprovalAlerts.name(row, asks(ref)))
        val b = base(ref, id, title, body + "\n" + AlertText.MUTE_HOW_LONG, if (done) AlertText.PUBLIC_DONE else AlertText.PUBLIC_NEEDS_YOU)
            .setContentText(AlertText.MUTE_HOW_LONG).setPriority(if (done) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_HIGH)
        for (how in MuteFor.entries) b.addAction(button(how.label, receiver(AlertIds.muteAction(how), ref, token, title, id * 4, mutable = false), unlock = false).build())
        post(id, b.build())
    }

    override fun finished(row: AgentRow) = finished(row, "")

    fun finished(row: AgentRow, note: String) {
        val id = AlertIds.notificationId(row.ref)
        val title = AlertText.title(row)
        val b = base(row.ref, id, title, AlertText.finishedBody(row) + if (note.isBlank()) "" else "\n" + note, AlertText.PUBLIC_DONE).setPriority(NotificationCompat.PRIORITY_DEFAULT)
        addButtons(b, AlertText.finishedButtons(row), row.ref, BlockToken(row.agent.turn, 0), title, id)
        post(id, b.build())
    }

    /** "Send test alert": on the same channel as the real ones, so it sounds and shows like them. Again on every tap. */
    fun test() {
        nm.cancel(AlertIds.TEST_NOTIFICATION)
        post(
            AlertIds.TEST_NOTIFICATION,
            NotificationCompat.Builder(context, AlertIds.CHANNEL_ALERTS)
                .setSmallIcon(R.drawable.ic_notify).setContentTitle("Test alert").setContentText("Alerts look and sound like this.")
                .setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(NotificationCompat.CATEGORY_MESSAGE).setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(context, 8, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                .build(),
        )
    }

    override fun cleared(ref: AgentRef) = nm.cancel(AlertIds.notificationId(ref))

    override fun clearAll() {
        nm.activeNotifications.filter { it.id >= 1000 }.forEach { nm.cancel(it.id) }
        nm.cancel(AlertIds.ROLLUP_NOTIFICATION)
    }

    /**
     * One silent summary above the per-agent alerts ("3 need you", the agents on separate lines, "1 working · 2 done" under it). Each
     * agent's own alert stays its child with its Approve / Deny / Reply buttons; the summary never makes a sound (children alert),
     * and goes when nobody needs you. Android shows the children alone while there is only one.
     */
    override fun rollUp(summary: RollUp?) {
        if (summary == null) { nm.cancel(AlertIds.ROLLUP_NOTIFICATION); return }
        val style = NotificationCompat.InboxStyle().setBigContentTitle(summary.title)
        summary.lines.forEach { style.addLine(it) }
        if (summary.more > 0) style.addLine("+${summary.more} more")
        style.setSummaryText(summary.subText)
        val open = PendingIntent.getActivity(
            context, 7,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        post(
            AlertIds.ROLLUP_NOTIFICATION,
            NotificationCompat.Builder(context, AlertIds.CHANNEL_ALERTS)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle(summary.title)
                .setContentText(summary.names)
                .setSubText(summary.subText)
                .setStyle(style)
                .setGroup(AlertIds.GROUP).setGroupSummary(true).setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
                .setContentIntent(open)
                .setOnlyAlertOnce(true).setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .privacy(summary.title)
                .build(),
        )
    }

    /** Replaces the alert with a one-line outcome and no buttons (what a tap on Approve or a Reply did, or why it did nothing). */
    fun result(ref: AgentRef, title: String, text: String) {
        val id = AlertIds.notificationId(ref)
        post(id, base(ref, id, title, text, AlertText.PUBLIC_UPDATED).setTimeoutAfter(20_000).setPriority(NotificationCompat.PRIORITY_LOW).build())
    }
}
