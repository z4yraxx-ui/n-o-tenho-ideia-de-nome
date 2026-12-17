package com.z4yraxx.vidaartificial.sim

class Creature(
    val id: Int,
    var x: Int,
    var y: Int,
    val genome: Genome,
    var energy: Float,
    var age: Int,
    val speciesId: Int
) {
    var dead = false

    /** Quantas células formam o corpo. 1 = criatura de uma célula só. */
    var cells = 1

    /** Quanta energia o corpo consegue guardar. */
    val capacity: Float get() = (10f + 20f * genome.g[Genome.SIZE]) * cells
}

class SpeciesInfo(
    val id: Int,
    val key: String,
    val bornTick: Int,
    val parentId: Int,
    var announced: Boolean = false
)

class WorldEvent(val tick: Int, val text: String)
