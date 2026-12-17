package com.z4yraxx.vidaartificial.sim

import kotlin.math.abs
import kotlin.math.min
import kotlin.random.Random

/**
 * "DNA" da criatura: cada gene é um número entre 0 e 1.
 * Nenhum gene diz "o que a criatura é": só como ela troca energia com o ambiente.
 */
class Genome(val g: FloatArray) {

    /** Agrupa genomas parecidos (3 faixas por gene). É assim que contamos "espécies". */
    fun key(): String {
        val sb = StringBuilder()
        for (v in g) sb.append(min(2, (v * 3f).toInt()))
        return sb.toString()
    }

    fun mutated(rng: Random): Genome {
        val n = g.copyOf()
        for (i in n.indices) {
            if (rng.nextFloat() < MUTATION_CHANCE) {
                val delta = (rng.nextFloat() + rng.nextFloat() + rng.nextFloat() - 1.5f) * 0.2f
                n[i] = (n[i] + delta).coerceIn(0f, 1f)
            }
        }
        return Genome(n)
    }

    fun encode(): String = g.joinToString(",")

    /** Diferença média entre dois genomas (0 = iguais). Usada para saber se podem se cruzar. */
    fun distance(o: Genome): Float {
        var s = 0f
        for (k in g.indices) s += abs(g[k] - o.g[k])
        return s / g.size
    }

    /** Mistura genes de dois pais: cada gene vem de um ou de outro. */
    fun crossWith(o: Genome, rng: Random): Genome =
        Genome(FloatArray(g.size) { if (rng.nextBoolean()) g[it] else o.g[it] })

    companion object {
        const val PHOTO = 0
        const val ABSORB = 1
        const val SPEED = 2
        const val SENSE = 3
        const val SIZE = 4
        const val THERMAL = 5
        const val TOL = 6
        const val DRY = 7
        const val REPRO = 8
        const val CLUSTER = 9
        const val N = 10

        const val MUTATION_CHANCE = 0.2f

        val NAMES = arrayOf(
            "Fotossíntese",
            "Absorção de nutrientes",
            "Mobilidade",
            "Percepção de nutrientes",
            "Tamanho",
            "Temperatura ideal",
            "Tolerância térmica",
            "Proteção contra ressecamento",
            "Limiar de reprodução",
            "Tendência a ficar em grupo"
        )

        /** A primeira célula não é projetada: cada gene sai sorteado. */
        fun random(rng: Random) = Genome(FloatArray(N) { rng.nextFloat() })

        fun decode(s: String): Genome {
            val parts = s.split(",")
            return Genome(FloatArray(N) { parts.getOrNull(it)?.toFloatOrNull() ?: 0f })
        }
    }
}
