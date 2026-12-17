package com.z4yraxx.vidaartificial.sim

class Creature(
    val id: Int,
    var x: Int,
    var y: Int,
    /** Uma entrada por célula do grupo. Cada célula tem seus próprios genes. */
    val cells: MutableList<Genome>,
    var energy: Float,
    var age: Int,
    val speciesId: Int
) {
    var dead = false

    /** Genes da célula fundadora: definem a espécie e as cores. */
    val genome: Genome get() = cells[0]

    /** Quanta energia o grupo consegue guardar: soma da capacidade de cada célula. */
    val capacity: Float get() {
        var s = 0f
        for (cell in cells) s += 10f + 20f * cell.g[Genome.SIZE]
        return s
    }
}

class SpeciesInfo(
    val id: Int,
    val key: String,
    val bornTick: Int,
    val parentId: Int,
    var announced: Boolean = false
)

class WorldEvent(val tick: Int, val text: String)
