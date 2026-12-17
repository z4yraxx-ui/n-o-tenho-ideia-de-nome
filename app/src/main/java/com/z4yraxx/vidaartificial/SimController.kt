package com.z4yraxx.vidaartificial

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.z4yraxx.vidaartificial.sim.H
import com.z4yraxx.vidaartificial.sim.W
import com.z4yraxx.vidaartificial.sim.World
import org.json.JSONObject
import java.io.File

/** Velocidades: ticks de simulação por quadro (um quadro ≈ 50 ms). 0 = pausa. */
val SPEEDS = listOf(
    "Pausa" to 0f,
    "0,25x" to 0.25f,
    "1x" to 1f,
    "5x" to 5f,
    "20x" to 20f,
    "50x" to 50f
)

class SimController(private val file: File) {
    var world: World = load() ?: World(System.nanoTime())
        private set

    /** Muda a cada quadro para a tela redesenhar. */
    var frame by mutableIntStateOf(0)
    var speedIndex by mutableIntStateOf(2)
    var selectedCreature by mutableIntStateOf(-1)
    var selectedCell by mutableIntStateOf(-1)

    private fun load(): World? = try {
        if (file.exists()) World.fromJson(JSONObject(file.readText())) else null
    } catch (e: Exception) {
        null
    }

    fun save() {
        try {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(world.toJson().toString())
            if (!tmp.renameTo(file)) {
                file.writeText(tmp.readText())
                tmp.delete()
            }
        } catch (e: Exception) {
            // salvar é "melhor esforço": o mundo continua rodando mesmo se falhar
        }
    }

    fun newWorld() {
        world = World(System.nanoTime())
        selectedCreature = -1
        selectedCell = -1
        save()
        frame++
    }

    fun seedCreatures() {
        world.seedCreatures(20)
        save()
        frame++
    }

    fun dryUpSoup() {
        world.dryUpSoup()
        world.resetMeters()
        save()
        frame++
    }

    fun onTap(fx: Float, fy: Float) {
        var best = -1
        var bestD = 2.25f
        for (c in world.creatures) {
            val dx = c.x + 0.5f - fx
            val dy = c.y + 0.5f - fy
            val d = dx * dx + dy * dy
            if (d < bestD) {
                bestD = d
                best = c.id
            }
        }
        selectedCreature = best
        selectedCell = fy.toInt().coerceIn(0, H - 1) * W + fx.toInt().coerceIn(0, W - 1)
        frame++
    }
}
