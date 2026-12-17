package com.z4yraxx.vidaartificial

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.z4yraxx.vidaartificial.sim.Creature
import com.z4yraxx.vidaartificial.sim.DAY_TICKS
import com.z4yraxx.vidaartificial.sim.Genome
import com.z4yraxx.vidaartificial.sim.H
import com.z4yraxx.vidaartificial.sim.MAX_POP
import com.z4yraxx.vidaartificial.sim.Terrain
import com.z4yraxx.vidaartificial.sim.W
import com.z4yraxx.vidaartificial.sim.World
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.min

@Composable
fun SimApp(controller: SimController) {
    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface(modifier = Modifier.fillMaxSize()) {
            SimScreen(controller)
        }
    }
}

@Composable
fun SimScreen(controller: SimController) {
    var showEvents by remember { mutableStateOf(false) }
    var confirmNew by remember { mutableStateOf(false) }

    // Laço da simulação: roda na thread principal, ~20 quadros por segundo.
    LaunchedEffect(controller) {
        var acc = 0f
        var frames = 0
        while (true) {
            val speed = SPEEDS[controller.speedIndex].second
            if (speed > 0f) {
                acc += speed
                val n = acc.toInt()
                acc -= n
                repeat(n) { controller.world.step() }
                frames++
                if (frames % 200 == 0) controller.save() // ~10 s
            }
            controller.frame++
            delay(50)
        }
    }

    val f = controller.frame // lê o estado para recompor a cada quadro
    val world = controller.world

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        StatsBar(world, f)

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(W.toFloat() / H)
                .pointerInput(controller) {
                    detectTapGestures { off ->
                        controller.onTap(off.x / size.width * W, off.y / size.height * H)
                    }
                }
        ) {
            controller.frame // assina o redesenho
            drawWorld(world, controller.selectedCreature)
        }

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SPEEDS.forEachIndexed { idx, (label, _) ->
                FilterChip(
                    selected = controller.speedIndex == idx,
                    onClick = { controller.speedIndex = idx },
                    label = { Text(label) }
                )
            }
        }

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(onClick = { showEvents = true }) { Text("Avisos (${world.events.size})") }
            OutlinedButton(onClick = { confirmNew = true }) { Text("Novo mundo") }
            OutlinedButton(onClick = { controller.dryUpSoup() }) { Text("Secar o caldo") }
            OutlinedButton(onClick = { controller.seedCreatures() }) { Text("Semear seres") }
        }

        Inspector(controller, world, f)
    }

    if (showEvents) {
        AlertDialog(
            onDismissRequest = { showEvents = false },
            confirmButton = { TextButton(onClick = { showEvents = false }) { Text("Fechar") } },
            title = { Text("Marcos do mundo") },
            text = {
                if (world.events.isEmpty()) {
                    Text("Nada aconteceu ainda. Talvez a vida demore a surgir, ou talvez nunca surja.")
                } else {
                    LazyColumn {
                        items(world.events.asReversed()) { e ->
                            Text(
                                "Dia ${e.tick / DAY_TICKS + 1}: ${e.text}",
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        )
    }

    if (confirmNew) {
        AlertDialog(
            onDismissRequest = { confirmNew = false },
            title = { Text("Começar um novo mundo?") },
            text = { Text("O mundo atual e tudo que evoluiu nele serão apagados.") },
            confirmButton = {
                TextButton(onClick = { controller.newWorld(); confirmNew = false }) { Text("Apagar e criar") }
            },
            dismissButton = { TextButton(onClick = { confirmNew = false }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun StatsBar(world: World, frame: Int) {
    val light = world.light()
    val phase = if (light > 0.02f) "dia" else "noite"
    @Suppress("UNUSED_EXPRESSION") frame
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Dia ${world.day} ($phase) • luz ${(light * 100).toInt()}%", style = MaterialTheme.typography.titleMedium)
            Text("Criaturas: ${world.population}/$MAX_POP • Espécies vivas: ${world.speciesAlive} • Já estabelecidas: ${world.speciesEstablished}")
            Text("Dias com seres: média ${"%.1f".format(world.dayPopAvg)} seres, energia ${"%.0f".format(world.dayEnAvg)} • " +
                "Noites com seres: média ${"%.1f".format(world.nightPopAvg)} seres, energia ${"%.0f".format(world.nightEnAvg)}",
                style = MaterialTheme.typography.bodySmall)
            Text("Tempo sem seres, somado: ${"%.1f".format(world.emptyDays)} dias", style = MaterialTheme.typography.bodySmall)
            Text("Por ser, por dia: luz +${"%.1f".format(world.lightGainPerDay)}, nutrientes +${"%.1f".format(world.nutrGainPerDay)}, gasto −${"%.1f".format(world.spentPerDay)}",
                style = MaterialTheme.typography.bodySmall)
            Text("Desde o dia ${world.sinceDay}: vivos que captam luz ${world.livePhoto}, que absorvem ${world.liveAbsorb}",
                style = MaterialTheme.typography.bodySmall)
            Text("Mortes: fome ${world.deaths[0]} (à noite ${world.deaths[2]}, longe do caldo ${world.deaths[3]}), velhice ${world.deaths[1]}",
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun cellColor(world: World, i: Int, dim: Float): Color {
    var r: Float
    var g: Float
    var b: Float
    when (world.terrain[i]) {
        Terrain.SOUP -> { r = 0.42f; g = 0.24f; b = 0.14f }
        Terrain.WATER -> { r = 0.10f; g = 0.30f; b = 0.50f }
        else -> {
            val m = world.moist[i]
            r = 0.50f + (0.30f - 0.50f) * m
            g = 0.42f + (0.48f - 0.42f) * m
            b = 0.25f + (0.25f - 0.25f) * m
        }
    }
    val n = world.nutr[i] * 0.18f
    r += n; g += n; b += n
    return Color(min(1f, r * dim), min(1f, g * dim), min(1f, b * dim))
}

fun creatureColor(c: Creature): Color {
    val g = c.genome.g
    return Color(
        0.2f + 0.8f * g[Genome.THERMAL],
        0.2f + 0.8f * g[Genome.PHOTO],
        0.2f + 0.8f * g[Genome.DRY]
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawWorld(world: World, selectedId: Int) {
    val cw = size.width / W
    val ch = size.height / H
    val dim = 0.62f + 0.38f * world.light()
    for (y in 0 until H) {
        for (x in 0 until W) {
            drawRect(
                color = cellColor(world, y * W + x, dim),
                topLeft = Offset(x * cw, y * ch),
                size = Size(cw + 0.6f, ch + 0.6f)
            )
        }
    }
    for (c in world.creatures) {
        val rad = cw * (0.28f + 0.22f * c.genome.g[Genome.SIZE]) * kotlin.math.sqrt(c.cells.size.toFloat())
        val center = Offset((c.x + 0.5f) * cw, (c.y + 0.5f) * ch)
        drawCircle(color = creatureColor(c), radius = rad, center = center)
        if (c.id == selectedId) {
            drawCircle(color = Color.White, radius = rad + cw * 0.35f, center = center, style = Stroke(width = 2f))
        }
    }
}

@Composable
private fun Inspector(controller: SimController, world: World, frame: Int) {
    @Suppress("UNUSED_EXPRESSION") frame
    val creature = world.creatures.firstOrNull { it.id == controller.selectedCreature }
    val cell = controller.selectedCell

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (creature != null) {
                CreatureInfo(world, creature)
            } else if (cell >= 0) {
                CellInfo(world, cell)
            } else {
                Text("Toque numa criatura (ou numa região do mapa) para inspecionar.")
            }
        }
    }
}

@Composable
private fun CellInfo(world: World, i: Int) {
    val light = world.light()
    Text("Região: ${Terrain.NAMES[world.terrain[i]]}", style = MaterialTheme.typography.titleMedium)
    Text("Temperatura: ${world.tempAt(i, light).toInt()} °C")
    Text("Nutrientes: ${(world.nutr[i] * 100).toInt()}%")
    if (world.terrain[i] == Terrain.LAND) {
        Text("Umidade: ${(world.moist[i] * 100).toInt()}%")
        Text("Minerais na rocha: ${(world.rock[i] * 100).toInt()}%")
    }
}

@Composable
private fun CreatureInfo(world: World, c: Creature) {
    val i = c.y * W + c.x
    val light = world.light()
    val swatch = creatureColor(c)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(
            modifier = Modifier
                .padding(top = 4.dp)
                .background(swatch)
                .padding(14.dp)
        ) {}
        Column {
            Text("Espécie ${c.speciesId} • criatura ${c.id}", style = MaterialTheme.typography.titleMedium)
            Text("Idade: ${c.age} ticks • Células: ${c.cells.size}")
        }
    }
    Text("Energia (fome): ${c.energy.toInt()} / ${c.capacity.toInt()}")
    LinearProgressIndicator(progress = { max(0f, min(1f, c.energy / c.capacity)) }, modifier = Modifier.fillMaxWidth())
    Text("Onde está: ${Terrain.NAMES[world.terrain[i]]}, ${world.tempAt(i, light).toInt()} °C" +
        if (world.terrain[i] == Terrain.LAND) ", umidade ${(world.moist[i] * 100).toInt()}%" else "")

    Text("Células: ${c.cells.size}", style = MaterialTheme.typography.titleSmall)
    c.cells.forEachIndexed { k, cell ->
        Text("Célula ${k + 1}: ${cellSummary(cell.g)}", style = MaterialTheme.typography.bodySmall)
    }

    Text("Cor (da célula fundadora): verde = fotossíntese (${pct(c.genome.g[Genome.PHOTO])}), " +
        "vermelho = calor (${pct(c.genome.g[Genome.THERMAL])}), " +
        "azul = proteção contra ressecamento (${pct(c.genome.g[Genome.DRY])}).")

    Text("Genes da célula fundadora", style = MaterialTheme.typography.titleSmall)
    for (k in 0 until Genome.N) {
        val v = c.genome.g[k]
        val extra = if (k == Genome.THERMAL) " (${(v * 80).toInt()} °C)" else ""
        Text("${Genome.NAMES[k]}: ${pct(v)}$extra", style = MaterialTheme.typography.bodySmall)
        LinearProgressIndicator(progress = { v }, modifier = Modifier.fillMaxWidth())
    }
}

/** Resumo curto do que uma célula faz, sem listar todos os genes. */
fun cellSummary(g: FloatArray): String {
    val traits = ArrayList<String>()
    if (g[Genome.PHOTO] > 0.6f) traits.add("capta luz")
    if (g[Genome.ABSORB] > 0.6f) traits.add("absorve nutrientes")
    if (g[Genome.SPEED] > 0.6f) traits.add("ajuda a se mover")
    if (g[Genome.DRY] > 0.6f) traits.add("protege contra ressecamento")
    if (g[Genome.THERMAL] > 0.7f) traits.add("prefere calor")
    else if (g[Genome.THERMAL] < 0.3f) traits.add("prefere frio")
    return if (traits.isEmpty()) "sem função marcante" else traits.joinToString(", ")
}

private fun pct(v: Float) = "${(v * 100).toInt()}%"
