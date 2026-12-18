package dev.dickey.herdroid.backend.tui

import dev.dickey.herdroid.backend.SpaceInfo
import dev.dickey.herdroid.backend.SpaceLayout
import dev.dickey.herdroid.backend.TabInfo

/**
 * The TUI's workspaces, tabs and panes as the shared [SpaceLayout], so the space screens need no second model: a workspace is a
 * space (its label is the name, its git checkout the folder), a tab is a tab (its label the name), a pane is a terminal (its pane
 * id is the agent id the app uses). Pure, so a JVM test can feed it a captured snapshot and check the result.
 *
 * Panes of a tab keep the order the snapshot lists them in; a pane whose tab the snapshot does not list is dropped, and a tab
 * with no pane is kept (it is an empty tab the user can still see in Herdr).
 */
object TuiSpaces {
    fun layout(snap: TuiSnapshot): SpaceLayout {
        val byWorkspace = LinkedHashMap<String, MutableMap<String, TabInfo>>()   // workspace id -> tab id -> tab
        for (t in snap.tabs) {
            if (t.tabId.isEmpty()) continue
            val ws = byWorkspace.getOrPut(t.workspaceId) { LinkedHashMap() }
            ws[t.tabId] = TabInfo(t.tabId, t.label, emptyList())
        }
        // Panes in snapshot order land in their tab's terminal list, so a tab's panes come out in the order Herdr lists them.
        for (p in snap.panes) {
            val tab = byWorkspace[p.workspaceId]?.get(p.tabId) ?: continue
            byWorkspace[p.workspaceId]!![p.tabId] = TabInfo(tab.id, tab.name, tab.terminals + p.paneId)
        }
        return SpaceLayout(
            snap.workspaces.mapNotNull { w ->
                if (w.workspaceId.isEmpty()) return@mapNotNull null
                val tabs = byWorkspace[w.workspaceId]?.values?.toList().orEmpty()
                SpaceInfo(w.workspaceId, w.label.orEmpty(), w.worktree?.checkoutPath.orEmpty(), tabs)
            },
            version = 0,
        )
    }
}