package com.z4yraxx.vidaartificial.sim

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Não testa "se a vida surge" (isso não é forçado de propósito).
 * Testa que o mundo roda sem quebrar e imprime um resumo de vários mundos.
 */
class WorldTest {

    @Test
    fun mundosRodamSemQuebrar() {
        for (seed in 1L..8L) {
            val w = World(seed)
            var firstLife = -1
            var maxPop = 0
            var maxPhoto = 0f
            var maxCells = 1
            var onLand = false
            val sb = StringBuilder()
            val total = 60000
            for (t in 1..total) {
                w.step()
                assertTrue("população passou do teto", w.population <= MAX_POP)
                if (firstLife < 0 && w.population > 0) firstLife = t
                maxPop = maxOf(maxPop, w.population)
                for (c in w.creatures) {
                    maxPhoto = maxOf(maxPhoto, c.genome.g[Genome.PHOTO])
                    maxCells = maxOf(maxCells, c.cells.size)
                    if (w.terrain[c.y * W + c.x] == Terrain.LAND) onLand = true
                    assertTrue("energia inválida", !c.energy.isNaN())
                }
                if (t % (total / 6) == 0) sb.append(" t$t:pop=${w.population},sp=${w.speciesAlive}")
            }
            println("SIMRESULT seed=$seed firstLife=$firstLife maxPop=$maxPop established=${w.speciesEstablished} maxPhoto=%.2f maxCells=$maxCells onLand=$onLand$sb".format(maxPhoto))
            w.events.takeLast(4).forEach { println("SIMRESULT     [${it.tick}] ${it.text}") }
        }
    }

    @Test
    fun salvarECarregarPreservaOMundo() {
        val w = World(42)
        repeat(20000) { w.step() }
        val w2 = World.fromJson(JSONObject(w.toJson().toString()))
        assertEquals(w.tick, w2.tick)
        assertEquals(w.population, w2.population)
        assertEquals(w.events.size, w2.events.size)
        repeat(1000) { w2.step() } // continua rodando depois de carregar
    }
}
