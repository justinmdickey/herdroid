package dev.dickey.herdroid.ui.spaces

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.SpaceGroup
import dev.dickey.herdroid.backend.SpaceLayout
import dev.dickey.herdroid.backend.Spaces
import dev.dickey.herdroid.data.Machine

/** The demo's spaces grouped as the app groups them, so a UI test never builds its own rows. */
object SpaceBoardFixture {
    fun rows(backend: HerdrBackend, machine: Machine): List<AgentRow> {
        val agents = backend.agents.value.filter { it.machineId == machine.id }
        val places = Spaces.places(backend.layout.value, agents)
        return agents.map { AgentRow(it, machine.name, places[it.id]) }
    }

    fun groups(backend: HerdrBackend, vararg machines: Machine): List<SpaceGroup> =
        SpaceBoard.of(machines.flatMap { rows(backend, it) }, machines.associate { it.id to backend.layout.value }, machines.toList(), showFinished = false).groups

    /** One space of the demo machine as a card, with its top-level rows. */
    fun groupOf(backend: HerdrBackend, machineId: String, machineName: String, spaceId: String): SpaceGroup {
        val mine = rows(backend, Machine(machineId, machineName, "demo", username = "demo")).filter { it.space?.spaceId == spaceId }
        val layout: SpaceLayout? = backend.layout.value
        val info = layout?.spaces?.firstOrNull { it.id == spaceId }
        return SpaceGroup(machineId, machineName, spaceId, info?.name.orEmpty(), info?.folder.orEmpty(), mine, 0)
    }
}