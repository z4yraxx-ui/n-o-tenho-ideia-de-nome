package com.z4yraxx.vidaartificial.sim

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

const val W = 64
const val H = 40
const val DAY_TICKS = 400
const val MAX_POP = 50
const val MAX_CELLS = 8

/** Fonte de caldo: anda pela água, some e reaparece. */
class Vent(var x: Int, var y: Int, var active: Boolean)

object Terrain {
    const val SOUP = 0   // caldo quente, rico em ingredientes
    const val WATER = 1  // água
    const val LAND = 2   // terra firme
    val NAMES = arrayOf("Caldo", "Água", "Terra")
}

/**
 * As regras do mundo. Nada aqui diz o que deve nascer: só o que custa viver
 * e o que o ambiente oferece. Mexer nesses números muda o tipo de mundo.
 */
object Rules {
    /** Chance por tick, em cada célula de caldo cheia de nutrientes, de uma protocélula surgir. */
    const val ABIOGENESIS_CHANCE = 0.000008f
    /** Chance menor, por tick, em qualquer célula de água rica em nutrientes (fora do caldo). */
    const val ABIOGENESIS_WATER_CHANCE = 0.0000008f
    const val SOUP_NUTRIENT_PER_TICK = 0.015f
    const val ENERGY_PER_NUTRIENT = 4f
    const val PHOTO_GAIN = 0.35f
}

private class ValueNoise(rng: Random, val nx: Int, val ny: Int) {
    private val v = Array(ny + 2) { FloatArray(nx + 2) { rng.nextFloat() } }

    fun at(fx: Float, fy: Float): Float {
        val x0 = fx.toInt()
        val y0 = fy.toInt()
        val tx = fx - x0
        val ty = fy - y0
        val sx = tx * tx * (3f - 2f * tx)
        val sy = ty * ty * (3f - 2f * ty)
        val a = v[y0][x0] * (1f - sx) + v[y0][x0 + 1] * sx
        val b = v[y0 + 1][x0] * (1f - sx) + v[y0 + 1][x0 + 1] * sx
        return a * (1f - sy) + b * sy
    }
}

class World(val seed: Long) {
    val terrain = IntArray(W * H)
    val nutr = FloatArray(W * H)
    val moist = FloatArray(W * H)
    /** Minerais guardados na rocha da terra: liberam nutrientes devagar (intemperismo). */
    val rock = FloatArray(W * H)

    var tick = 0
    var rng: Random = Random(seed xor 0x5DEECE66DL)

    val creatures = ArrayList<Creature>()
    private val newborns = ArrayList<Creature>()
    private var nextCreatureId = 1

    val speciesByKey = HashMap<String, Int>()
    val speciesInfo = HashMap<Int, SpeciesInfo>()
    private var nextSpeciesId = 1

    val events = ArrayList<WorldEvent>()
    private val milestones = HashSet<String>()
    private var lifeAlive = false

    /** Espécies vivas agora e espécies já estabelecidas na história (atualizado a cada 10 ticks). */
    var speciesAlive = 0
        private set
    var speciesEstablished = 0
        private set
    private val aliveCounts = HashMap<Int, Int>()

    private var soupCells = IntArray(0)
    private val tmp = FloatArray(W * H)

    val vents = ArrayList<Vent>()

    // fluxo de energia acumulado: [1] gasto, [2] ticks-ser vividos, [3] ganho com luz, [4] ganho com nutrientes
    val flow = DoubleArray(5)

    /** Mortes: [0] por fome, [1] por velhice, [2] por fome à noite, [3] por fome longe do caldo. */
    val deaths = IntArray(4)

    /** Tick em que os medidores começaram a contar (muda quando o caldo é secado). */
    var sinceTick = 0
        private set

    val sinceDay: Int get() = sinceTick / DAY_TICKS + 1
    val livePhoto: Int get() = creatures.count { it.genome.g[Genome.PHOTO] > it.genome.g[Genome.ABSORB] }
    val liveAbsorb: Int get() = creatures.count { it.genome.g[Genome.PHOTO] <= it.genome.g[Genome.ABSORB] }

    /** Zera medidores, fluxos e mortes, para contar só o que acontece daqui pra frente. */
    fun resetMeters() {
        meters.fill(0.0)
        flow.fill(0.0)
        deaths.fill(0)
        sinceTick = tick
    }

    private fun nearSoup(i: Int): Boolean {
        val cx = i % W
        val cy = i / W
        for (y in max(0, cy - 2)..min(H - 1, cy + 2)) {
            for (x in max(0, cx - 2)..min(W - 1, cx + 2)) {
                if (terrain[y * W + x] == Terrain.SOUP) return true
            }
        }
        return false
    }

    /** Por ser, por dia (média): quanto vem da luz, dos nutrientes e quanto é gasto. */
    val lightGainPerDay: Float get() = perDay(3)
    val nutrGainPerDay: Float get() = perDay(4)
    val spentPerDay: Float get() = perDay(1)
    private fun perDay(k: Int): Float = if (flow[2] == 0.0) 0f else (flow[k] / flow[2] * DAY_TICKS).toFloat()

    // medidores acumulados desde o começo do mundo (salvos junto com ele):
    // [0] ticks de dia com seres, [1] soma de seres em dia, [2] soma de energia em dia,
    // [3] ticks de noite com seres, [4] soma de seres em noite, [5] soma de energia em noite,
    // [6] ticks sem nenhum ser
    val meters = DoubleArray(7)

    val dayPopAvg: Float get() = if (meters[0] == 0.0) 0f else (meters[1] / meters[0]).toFloat()
    val dayEnAvg: Float get() = if (meters[0] == 0.0) 0f else (meters[2] / meters[0]).toFloat()
    val nightPopAvg: Float get() = if (meters[3] == 0.0) 0f else (meters[4] / meters[3]).toFloat()
    val nightEnAvg: Float get() = if (meters[3] == 0.0) 0f else (meters[5] / meters[3]).toFloat()

    /** Tempo somado sem nenhum ser, em dias de simulação. */
    val emptyDays: Float get() = (meters[6] / DAY_TICKS).toFloat()

    private fun recordPhase(light: Float) {
        if (creatures.isEmpty()) {
            meters[6] += 1.0
            return
        }
        val pop = creatures.size.toDouble()
        val en = creatures.sumOf { it.energy.toDouble() } / pop
        if (light > 0.02f) {
            meters[0] += 1.0; meters[1] += pop; meters[2] += en
        } else {
            meters[3] += 1.0; meters[4] += pop; meters[5] += en
        }
    }

    init {
        generateTerrain()
    }

    // ---------------------------------------------------------------- mundo

    private fun generateTerrain() {
        val r = Random(seed)
        val coarse = ValueNoise(r, W / 8, H / 8)
        val fine = ValueNoise(r, W / 4, H / 4)
        for (y in 0 until H) {
            for (x in 0 until W) {
                val h = 0.65f * coarse.at(x / 8f, y / 8f) +
                    0.35f * fine.at(x / 4f, y / 4f) +
                    0.45f * (x / (W - 1f) - 0.5f)
                terrain[y * W + x] = if (h < 0.5f) Terrain.WATER else Terrain.LAND
            }
        }
        // "chaminés" quentes no fundo da água: é lá que fica o caldo
        val waterCells = (0 until W * H).filter { terrain[it] == Terrain.WATER && it % W < W * 6 / 10 }
        val pool = if (waterCells.isEmpty()) (0 until W * H).filter { terrain[it] == Terrain.WATER } else waterCells
        if (pool.isNotEmpty()) {
            repeat(2) {
                val c = pool[r.nextInt(pool.size)]
                val cx = c % W
                val cy = c / W
                vents.add(Vent(cx, cy, true))
                for (y in max(0, cy - 3)..min(H - 1, cy + 3)) {
                    for (x in max(0, cx - 3)..min(W - 1, cx + 3)) {
                        val dx = x - cx
                        val dy = y - cy
                        if (dx * dx + dy * dy <= 5 && terrain[y * W + x] == Terrain.WATER) {
                            terrain[y * W + x] = Terrain.SOUP
                        }
                    }
                }
            }
        }
        soupCells = (0 until W * H).filter { terrain[it] == Terrain.SOUP }.toIntArray()
        for (i in 0 until W * H) {
            when (terrain[i]) {
                Terrain.SOUP -> nutr[i] = 0.8f
                Terrain.LAND -> { moist[i] = 0.5f; rock[i] = 0.4f }
            }
        }
    }

    private fun paint(cx: Int, cy: Int, soup: Boolean) {
        for (y in max(0, cy - 2)..min(H - 1, cy + 2)) {
            for (x in max(0, cx - 2)..min(W - 1, cx + 2)) {
                val dx = x - cx
                val dy = y - cy
                if (dx * dx + dy * dy > 5) continue
                val i = y * W + x
                if (soup) {
                    if (terrain[i] == Terrain.WATER) {
                        terrain[i] = Terrain.SOUP
                        nutr[i] = max(nutr[i], 0.8f)
                    }
                } else if (terrain[i] == Terrain.SOUP) {
                    terrain[i] = Terrain.WATER
                }
            }
        }
    }

    private fun randomWaterNear(cx: Int, cy: Int, radius: Int): IntArray? {
        val cands = ArrayList<Int>()
        for (y in max(0, cy - radius)..min(H - 1, cy + radius)) {
            for (x in max(0, cx - radius)..min(W - 1, cx + radius)) {
                if (terrain[y * W + x] == Terrain.WATER) cands.add(y * W + x)
            }
        }
        if (cands.isEmpty()) return null
        val i = cands[rng.nextInt(cands.size)]
        return intArrayOf(i % W, i / W)
    }

    /** Uma vez por dia: as fontes de caldo andam pela água, somem e reaparecem. */
    private fun moveVents() {
        for (v in vents) {
            val r = rng.nextFloat()
            if (v.active) {
                if (r < 0.15f) {
                    paint(v.x, v.y, false)
                    v.active = false
                    log("Uma fonte de caldo secou.")
                } else if (r < 0.45f) {
                    val next = randomWaterNear(v.x, v.y, 5)
                    if (next != null) {
                        paint(v.x, v.y, false)
                        v.x = next[0]
                        v.y = next[1]
                        paint(v.x, v.y, true)
                    }
                }
            } else if (r < 0.25f) {
                val spot = randomWaterNear(W / 2, H / 2, max(W, H))
                if (spot != null) {
                    v.x = spot[0]
                    v.y = spot[1]
                    v.active = true
                    paint(v.x, v.y, true)
                    log("Uma nova fonte de caldo apareceu.")
                }
            }
        }
        soupCells = (0 until W * H).filter { terrain[it] == Terrain.SOUP }.toIntArray()
    }

    /** Experimento: tira todo o caldo do mapa de uma vez e desliga as fontes, para não voltar. */
    /** Experimento: coloca seres com genes sorteados na água, sem esperar a vida surgir sozinha. */
    fun seedCreatures(n: Int) {
        repeat(n) {
            if (creatures.size + newborns.size >= MAX_POP) return@repeat
            val spot = randomWaterNear(W / 2, H / 2, max(W, H)) ?: return@repeat
            addCreature(spot[0], spot[1], Genome.random(rng), 8f, 0)
        }
        creatures.addAll(newborns)
        newborns.clear()
        log("Seres semeados para experimento.")
    }

    fun dryUpSoup() {
        for (i in 0 until W * H) {
            if (terrain[i] == Terrain.SOUP) terrain[i] = Terrain.WATER
        }
        vents.clear()
        soupCells = IntArray(0)
        log("Experimento: todo o caldo foi retirado do mapa.")
    }

    fun light(): Float {
        val ph = (tick % DAY_TICKS) / DAY_TICKS.toFloat()
        return max(0f, sin(2.0 * PI * ph).toFloat())
    }

    fun tempAt(i: Int, light: Float): Float = when (terrain[i]) {
        Terrain.SOUP -> 52f + 6f * light
        Terrain.WATER -> 15f + 6f * light
        else -> 6f + 24f * light
    }

    val day: Int get() = tick / DAY_TICKS + 1
    val population: Int get() = creatures.size

    private fun isFluid(i: Int) = terrain[i] != Terrain.LAND

    private fun updateEnvironment(light: Float) {
        // nutrientes: difundem pela água, o caldo produz, a água perde um pouco
        for (y in 0 until H) {
            for (x in 0 until W) {
                val i = y * W + x
                if (isFluid(i)) {
                    var sum = 0f
                    var cnt = 0
                    if (x > 0 && isFluid(i - 1)) { sum += nutr[i - 1]; cnt++ }
                    if (x < W - 1 && isFluid(i + 1)) { sum += nutr[i + 1]; cnt++ }
                    if (y > 0 && isFluid(i - W)) { sum += nutr[i - W]; cnt++ }
                    if (y < H - 1 && isFluid(i + W)) { sum += nutr[i + W]; cnt++ }
                    var n = nutr[i] + 0.12f * (sum - cnt * nutr[i])
                    if (terrain[i] == Terrain.SOUP) n += Rules.SOUP_NUTRIENT_PER_TICK
                    else n *= 0.996f
                    tmp[i] = min(1f, max(0f, n))
                } else {
                    tmp[i] = nutr[i] * 0.999f
                }
            }
        }
        System.arraycopy(tmp, 0, nutr, 0, W * H)

        // intemperismo: a rocha solta minerais aos poucos, mais rápido com umidade
        for (y in 0 until H) {
            for (x in 0 until W) {
                val i = y * W + x
                if (terrain[i] != Terrain.LAND || rock[i] <= 0f) continue
                val rel = min(rock[i], 0.0004f * (0.5f + moist[i]))
                rock[i] -= rel
                nutr[i] = min(1f, nutr[i] + rel)
            }
        }

        // escoamento: a chuva leva uma parte dos nutrientes da terra molhada para a água vizinha
        for (y in 0 until H) {
            for (x in 0 until W) {
                val i = y * W + x
                if (terrain[i] != Terrain.LAND || moist[i] < 0.5f || nutr[i] < 0.05f) continue
                val nb = when {
                    x > 0 && isFluid(i - 1) -> i - 1
                    x < W - 1 && isFluid(i + 1) -> i + 1
                    y > 0 && isFluid(i - W) -> i - W
                    y < H - 1 && isFluid(i + W) -> i + W
                    else -> -1
                }
                if (nb >= 0) {
                    val mv = nutr[i] * 0.01f
                    nutr[i] -= mv
                    nutr[nb] = min(1f, nutr[nb] + mv)
                }
            }
        }

        // umidade da terra: seca com o calor, a beira d'água mantém úmida
        for (y in 0 until H) {
            for (x in 0 until W) {
                val i = y * W + x
                if (terrain[i] != Terrain.LAND) continue
                val t = tempAt(i, light)
                var m = moist[i] - 0.0012f * (1f + max(0f, t - 20f) / 15f)
                val nearWater = (x > 0 && isFluid(i - 1)) || (x < W - 1 && isFluid(i + 1)) ||
                    (y > 0 && isFluid(i - W)) || (y < H - 1 && isFluid(i + W))
                if (nearWater) m += 0.01f
                moist[i] = min(1f, max(0f, m))
            }
        }

        // chuva: molha um pedaço da terra e traz um pouco de nutrientes
        if (rng.nextFloat() < 0.008f) {
            val cx = rng.nextInt(W)
            val cy = rng.nextInt(H)
            for (y in max(0, cy - 7)..min(H - 1, cy + 7)) {
                for (x in max(0, cx - 7)..min(W - 1, cx + 7)) {
                    val dx = x - cx
                    val dy = y - cy
                    val i = y * W + x
                    if (dx * dx + dy * dy <= 49 && terrain[i] == Terrain.LAND) {
                        moist[i] = min(1f, moist[i] + 0.7f)
                        nutr[i] = min(1f, nutr[i] + 0.05f)
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- vida

    private fun log(text: String) {
        events.add(WorldEvent(tick, text))
        if (events.size > 150) events.removeAt(0)
    }

    private fun speciesFor(genome: Genome, parentSpecies: Int): Int {
        val k = genome.key()
        speciesByKey[k]?.let { return it }
        val id = nextSpeciesId++
        speciesByKey[k] = id
        speciesInfo[id] = SpeciesInfo(id, k, tick, parentSpecies)
        return id
    }

    private fun addCreature(x: Int, y: Int, genome: Genome, energy: Float, parentSpecies: Int): Creature {
        val c = Creature(nextCreatureId++, x, y, mutableListOf(genome), energy, 0, speciesFor(genome, parentSpecies))
        newborns.add(c)
        if (genome.g[Genome.PHOTO] >= 0.6f && milestones.add("photo")) {
            log("Surgiu a primeira criatura com fotossíntese forte (espécie ${c.speciesId}).")
        }
        return c
    }

    private fun tryAbiogenesis() {
        if (creatures.size + newborns.size >= MAX_POP) return
        for (i in soupCells) {
            if (nutr[i] > 0.5f && rng.nextFloat() < Rules.ABIOGENESIS_CHANCE) {
                spawnFirstLife(i)
                return
            }
        }
        for (i in 0 until W * H) {
            if (terrain[i] == Terrain.WATER && nutr[i] > 0.6f &&
                rng.nextFloat() < Rules.ABIOGENESIS_WATER_CHANCE
            ) {
                spawnFirstLife(i)
                return
            }
        }
    }

    private fun spawnFirstLife(i: Int) {
        val c = addCreature(i % W, i / W, Genome.random(rng), 8f, 0)
        if (milestones.add("life")) {
            log("A primeira vida surgiu! (espécie ${c.speciesId})")
        }
    }

    private fun avgGene(c: Creature, idx: Int): Float =
        c.cells.sumOf { it.g[idx].toDouble() }.toFloat() / c.cells.size

    /** Parceiro próximo e parecido o bastante para se cruzar. */
    private fun findPartner(c: Creature): Creature? =
        creatures.firstOrNull {
            it !== c && !it.dead && abs(it.x - c.x) <= 3 && abs(it.y - c.y) <= 3 &&
                it.energy > 0.3f * it.capacity && it.genome.distance(c.genome) < 0.25f
        }

    private fun stepCreature(c: Creature, light: Float) {
        var i = c.y * W + c.x
        val t = tempAt(i, light)
        c.age++
        flow[2] += 1.0
        var e = c.energy

        // cada célula ganha e gasta energia com os próprios genes; a energia é do grupo
        for (cell in c.cells) {
            val gn = cell.g
            val pg = gn[Genome.PHOTO] * light * Rules.PHOTO_GAIN
            e += pg
            flow[3] += pg
            val take = min(nutr[i], gn[Genome.ABSORB] * 0.12f)
            nutr[i] -= take
            e += take * Rules.ENERGY_PER_NUTRIENT
            flow[4] += take * Rules.ENERGY_PER_NUTRIENT

            var cost = 0.02f + 0.05f * gn[Genome.SIZE] + 0.02f * gn[Genome.PHOTO] +
                0.03f * gn[Genome.DRY] + 0.02f * gn[Genome.SENSE] + 0.02f * gn[Genome.TOL]
            val outOfRange = abs(t - gn[Genome.THERMAL] * 80f) - (3f + gn[Genome.TOL] * 25f)
            if (outOfRange > 0f) cost += outOfRange * 0.015f
            if (terrain[i] == Terrain.LAND) {
                cost += (1f - moist[i]) * (1f - gn[Genome.DRY]) * 0.25f
            }
            e -= cost
            flow[1] += cost
        }

        val speed = avgGene(c, Genome.SPEED)
        val sense = avgGene(c, Genome.SENSE)
        val size = avgGene(c, Genome.SIZE)

        // movimento do grupo
        if (rng.nextFloat() < speed * 0.5f) {
            var nx = c.x
            var ny = c.y
            if (rng.nextFloat() < sense) {
                var best = -1f
                for (dy in -1..1) for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val xx = c.x + dx
                    val yy = c.y + dy
                    if (xx < 0 || yy < 0 || xx >= W || yy >= H) continue
                    val v = nutr[yy * W + xx] + rng.nextFloat() * 0.01f
                    if (v > best) { best = v; nx = xx; ny = yy }
                }
            } else {
                nx = (c.x + rng.nextInt(3) - 1).coerceIn(0, W - 1)
                ny = (c.y + rng.nextInt(3) - 1).coerceIn(0, H - 1)
            }
            if (nx != c.x || ny != c.y) {
                c.x = nx
                c.y = ny
                i = ny * W + nx
                val mc = 0.03f * (1f + size) * c.cells.size
                e -= mc
                flow[1] += mc
                if (terrain[i] == Terrain.LAND && milestones.add("land")) {
                    log("Uma criatura chegou à terra firme (espécie ${c.speciesId}).")
                }
            }
        }

        // reprodução: ou o grupo cresce uma célula nova (genes copiados de uma célula
        // existente, com mutação), ou se separa em um novo ser
        val cap = c.capacity
        val threshold = cap * (0.5f + 0.45f * avgGene(c, Genome.REPRO))
        if (e >= threshold) {
            if (c.cells.size < MAX_CELLS && rng.nextFloat() < avgGene(c, Genome.CLUSTER)) {
                c.cells.add(c.cells[rng.nextInt(c.cells.size)].mutated(rng))
                e *= 0.5f
                if (c.cells.size == 2 && milestones.add("colony")) {
                    log("Surgiu o primeiro grupo de células (espécie ${c.speciesId}).")
                }
                if (c.cells.size == MAX_CELLS && milestones.add("bigcolony")) {
                    log("Um ser chegou a $MAX_CELLS células presas umas às outras.")
                }
            } else if (creatures.size + newborns.size < MAX_POP) {
                val half = e * 0.5f
                e = half
                val cx = (c.x + rng.nextInt(3) - 1).coerceIn(0, W - 1)
                val cy = (c.y + rng.nextInt(3) - 1).coerceIn(0, H - 1)
                val partner = findPartner(c)
                val child = if (partner != null && rng.nextFloat() < 0.7f) {
                    // reprodução sexuada: o filho mistura genes de dois seres
                    partner.energy *= 0.9f
                    if (milestones.add("sex")) {
                        log("Dois seres se reproduziram juntos pela primeira vez (espécie ${c.speciesId}).")
                    }
                    c.genome.crossWith(partner.genome, rng).mutated(rng)
                } else {
                    // reprodução assexuada: um ser só, com cópia mutada
                    c.cells[rng.nextInt(c.cells.size)].mutated(rng)
                }
                addCreature(cx, cy, child, half, c.speciesId)
            }
        }

        // morte
        val maxAge = 3000 + (3000f * size).toInt()
        if (e <= 0f || c.age > maxAge) {
            c.dead = true
            if (c.age > maxAge && e > 0f) {
                deaths[1]++
            } else {
                deaths[0]++
                if (light <= 0.02f) deaths[2]++
                if (!nearSoup(i)) deaths[3]++
            }
            // o corpo volta para o ambiente como nutriente
            // decomposição: quase tudo que o ser acumulou volta ao ambiente como nutriente
            nutr[i] = min(1f, nutr[i] + cap * 0.3f)
        }
        c.energy = min(e, cap)
    }

    private fun updateSpeciesStats() {
        aliveCounts.clear()
        for (c in creatures) aliveCounts[c.speciesId] = (aliveCounts[c.speciesId] ?: 0) + 1
        speciesAlive = aliveCounts.size
        for ((id, n) in aliveCounts) {
            val info = speciesInfo[id] ?: continue
            if (n >= 4 && !info.announced) {
                info.announced = true
                val from = if (info.parentId != 0) " (descendente da espécie ${info.parentId})" else ""
                log("Espécie $id se estabeleceu$from.")
            }
        }
        var established = 0
        for (info in speciesInfo.values) {
            if (info.announced) {
                established++
                if (aliveCounts[info.id] == null && info.announced && !milestones.contains("ext${info.id}")) {
                    milestones.add("ext${info.id}")
                    log("A espécie ${info.id} foi extinta.")
                }
            }
        }
        speciesEstablished = established
    }

    fun step() {
        tick++
        val light = light()
        updateEnvironment(light)
        if (tick % DAY_TICKS == 0) moveVents()
        tryAbiogenesis()

        val n = creatures.size
        for (k in 0 until n) {
            val c = creatures[k]
            if (!c.dead) stepCreature(c, light)
        }
        creatures.removeAll { it.dead }
        creatures.addAll(newborns)
        newborns.clear()

        if (creatures.size >= MAX_POP && milestones.add("cap")) {
            log("A população chegou ao teto de $MAX_POP criaturas.")
        }
        if (creatures.isNotEmpty()) {
            lifeAlive = true
        } else if (lifeAlive) {
            lifeAlive = false
            log("Todas as criaturas morreram.")
        }
        recordPhase(light)
        if (tick % 10 == 0) updateSpeciesStats()
    }

    // ---------------------------------------------------------------- salvar

    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("v", 1)
        o.put("seed", seed)
        o.put("tick", tick)
        o.put("nextCreature", nextCreatureId)
        o.put("nextSpecies", nextSpeciesId)
        o.put("lifeAlive", lifeAlive)
        o.put("nutr", nutr.joinToString(","))
        o.put("terrain", terrain.joinToString(","))
        o.put("vents", vents.joinToString(";") { "${it.x},${it.y},${if (it.active) 1 else 0}" })
        o.put("moist", moist.joinToString(","))
        o.put("rock", rock.joinToString(","))
        o.put("meters", meters.joinToString(","))
        o.put("flow", flow.joinToString(","))
        o.put("deaths", deaths.joinToString(","))
        o.put("since", sinceTick)

        val cs = JSONArray()
        for (c in creatures) {
            val j = JSONObject()
            j.put("id", c.id); j.put("x", c.x); j.put("y", c.y)
            j.put("e", c.energy.toDouble()); j.put("age", c.age); j.put("sp", c.speciesId)
            j.put("g", c.cells.joinToString(";") { it.encode() })
            cs.put(j)
        }
        o.put("creatures", cs)

        val ss = JSONArray()
        for (s in speciesInfo.values) {
            val j = JSONObject()
            j.put("id", s.id); j.put("key", s.key); j.put("born", s.bornTick)
            j.put("parent", s.parentId); j.put("ann", s.announced)
            ss.put(j)
        }
        o.put("species", ss)

        val ev = JSONArray()
        for (e in events) {
            val j = JSONObject()
            j.put("t", e.tick); j.put("s", e.text)
            ev.put(j)
        }
        o.put("events", ev)
        o.put("milestones", JSONArray(milestones.toList()))
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): World {
            val w = World(o.getLong("seed"))
            w.tick = o.getInt("tick")
            w.rng = Random(w.seed + w.tick)
            w.nextCreatureId = o.getInt("nextCreature")
            w.nextSpeciesId = o.getInt("nextSpecies")
            w.lifeAlive = o.optBoolean("lifeAlive", false)

            fun fill(dst: FloatArray, s: String) {
                val p = s.split(",")
                for (i in dst.indices) dst[i] = p.getOrNull(i)?.toFloatOrNull() ?: 0f
            }
            fill(w.nutr, o.getString("nutr"))
            fill(w.moist, o.getString("moist"))
            if (o.has("deaths")) {
                val dp = o.getString("deaths").split(",")
                for (k in w.deaths.indices) w.deaths[k] = dp.getOrNull(k)?.toIntOrNull() ?: 0
                w.sinceTick = o.optInt("since", 0)
            }
            if (o.has("flow")) {
                val fp = o.getString("flow").split(",")
                for (k in w.flow.indices) w.flow[k] = fp.getOrNull(k)?.toDoubleOrNull() ?: 0.0
            }
            if (o.has("rock")) fill(w.rock, o.getString("rock"))
            if (o.has("meters")) {
                val mp = o.getString("meters").split(",")
                for (k in w.meters.indices) w.meters[k] = mp.getOrNull(k)?.toDoubleOrNull() ?: 0.0
            }
            if (o.has("terrain")) {
                val tp = o.getString("terrain").split(",")
                for (k in w.terrain.indices) w.terrain[k] = tp.getOrNull(k)?.toIntOrNull() ?: Terrain.WATER
                w.vents.clear()
                for (v in o.getString("vents").split(";")) {
                    val p = v.split(",")
                    if (p.size == 3) w.vents.add(Vent(p[0].toInt(), p[1].toInt(), p[2] == "1"))
                }
                w.soupCells = (0 until W * H).filter { w.terrain[it] == Terrain.SOUP }.toIntArray()
            }

            val cs = o.getJSONArray("creatures")
            for (k in 0 until cs.length()) {
                val j = cs.getJSONObject(k)
                val cells = j.getString("g").split(";").map { Genome.decode(it) }.toMutableList()
                w.creatures.add(
                    Creature(
                        j.getInt("id"), j.getInt("x"), j.getInt("y"), cells,
                        j.getDouble("e").toFloat(), j.getInt("age"), j.getInt("sp")
                    )
                )
            }
            val ss = o.getJSONArray("species")
            for (k in 0 until ss.length()) {
                val j = ss.getJSONObject(k)
                val info = SpeciesInfo(j.getInt("id"), j.getString("key"), j.getInt("born"), j.getInt("parent"), j.getBoolean("ann"))
                w.speciesInfo[info.id] = info
                w.speciesByKey[info.key] = info.id
            }
            val ev = o.getJSONArray("events")
            for (k in 0 until ev.length()) {
                val j = ev.getJSONObject(k)
                w.events.add(WorldEvent(j.getInt("t"), j.getString("s")))
            }
            val ms = o.getJSONArray("milestones")
            for (k in 0 until ms.length()) w.milestones.add(ms.getString(k))
            w.updateSpeciesStats()
            return w
        }
    }
}
