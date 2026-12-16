package dev.dickey.herdroid.conn

import dev.dickey.herdroid.backend.BackendKind

/** When the server a machine is set to stops answering but the other one does, which one to offer. */
object ServerSwitch {
    /** The kind to suggest instead of [chosen], or null: Auto and Both adapt by themselves, and nothing is offered when the chosen server answers or neither does. */
    fun suggestion(chosen: BackendKind, scan: ServerScan): BackendKind? = when {
        chosen == BackendKind.Core && !scan.hasCore && scan.hasTui -> BackendKind.Tui
        chosen == BackendKind.Tui && !scan.hasTui && scan.hasCore -> BackendKind.Core
        else -> null
    }

    /** A plain sentence for each choice in the picker. */
    fun explain(k: BackendKind, scan: ServerScan): String? = when (k) {
        BackendKind.Auto -> "Uses whatever answers" + (scan.auto()?.let { ": " + it.label } ?: "")
        BackendKind.Both -> "Shows the sessions of both servers as one machine"
        BackendKind.Core -> if (scan.hasCore) "version " + scan.coreVersion else "not answering"
        BackendKind.Tui -> if (scan.hasTui) "version " + scan.tuiVersion else "not answering"
    }
}
