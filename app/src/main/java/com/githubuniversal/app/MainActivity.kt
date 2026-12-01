package com.githubuniversal.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.githubuniversal.app.analysis.InstallationPlanner
import com.githubuniversal.app.data.FavoriteStore
import com.githubuniversal.app.data.GitHubApi
import com.githubuniversal.app.data.GitHubRepository
import com.githubuniversal.app.data.RepositoryArchiveManager
import com.githubuniversal.app.data.RepositoryInspection
import com.githubuniversal.app.device.DeviceProbe
import com.githubuniversal.app.engines.ExecutionEngineRegistry
import com.githubuniversal.app.engines.TermuxBridge
import com.githubuniversal.app.engines.TermuxCommandPlanner
import com.githubuniversal.app.engines.TermuxCommandSpec
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            UniversalTheme {
                GitHubUniversalApp()
            }
        }
    }
}

private enum class AppTab(val title: String, val symbol: String) {
    EXPLORE("Explorar", "⌕"),
    SAVED("Guardadas", "★"),
    PREPARE("Preparar", "✓"),
    RUN("Ejecutar", "▶")
}

@Composable
private fun UniversalTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = Color(0xFF9CC7FF),
        secondary = Color(0xFF80CBC4),
        background = Color(0xFF0B1020),
        surface = Color(0xFF151D31),
        surfaceVariant = Color(0xFF202B43)
    )
    MaterialTheme(colorScheme = colors, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GitHubUniversalApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf(AppTab.EXPLORE) }
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<GitHubRepository>()) }
    var favorites by remember { mutableStateOf(FavoriteStore.load(context)) }
    var selected by remember { mutableStateOf<GitHubRepository?>(null) }
    var inspection by remember { mutableStateOf<RepositoryInspection?>(null) }
    var searching by remember { mutableStateOf(false) }
    var analyzing by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var preparedMessage by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    fun toggleFavorite(repository: GitHubRepository) {
        val exists = favorites.any { it.id == repository.id }
        val updated = if (exists) favorites.filterNot { it.id == repository.id } else favorites + repository
        favorites = updated
        FavoriteStore.save(context, updated)
    }

    fun openRepository(repository: GitHubRepository) {
        selected = repository
        inspection = null
        preparedMessage = null
        error = null
        tab = AppTab.PREPARE
    }

    fun searchRepositories() {
        scope.launch {
            searching = true
            error = null
            try {
                results = GitHubApi.searchRepositories(query)
                if (results.isEmpty()) error = "No encontramos resultados. Prueba con otras palabras."
            } catch (exception: Exception) {
                error = exception.message ?: "No se pudo completar la búsqueda."
            } finally {
                searching = false
            }
        }
    }

    fun prepareSelectedFiles() {
        val repository = selected
        val currentInspection = inspection
        if (repository == null || currentInspection == null) {
            error = "Analiza primero el proyecto para fijar la versión exacta que se preparará."
            return
        }
        scope.launch {
            downloading = true
            error = null
            preparedMessage = null
            try {
                val prepared = RepositoryArchiveManager.prepare(context, repository, currentInspection.commitSha)
                preparedMessage = "Proyecto preparado: " + prepared.extractedFiles +
                    " archivos, " + (prepared.extractedBytes / (1024 * 1024)) + " MB. Guardado en el espacio privado de la aplicación."
            } catch (exception: Exception) {
                error = exception.message ?: "No se pudieron preparar los archivos."
            } finally {
                downloading = false
            }
        }
    }

    fun analyzeSelected() {
        val repository = selected ?: return
        scope.launch {
            analyzing = true
            error = null
            try {
                inspection = GitHubApi.inspectRepository(repository, DeviceProbe.inspect(context).abis.toSet())
            } catch (exception: Exception) {
                error = exception.message ?: "No se pudo analizar este repositorio."
            } finally {
                analyzing = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("GitHub Universal", fontWeight = FontWeight.Bold)
                        Text("Descubre · comprende · prepara", style = MaterialTheme.typography.labelSmall)
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                AppTab.entries.forEach { item ->
                    NavigationBarItem(
                        selected = tab == item,
                        onClick = { tab = item },
                        icon = { Text(item.symbol, style = MaterialTheme.typography.titleMedium) },
                        label = { Text(item.title) }
                    )
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (tab) {
                AppTab.EXPLORE -> ExploreScreen(
                    query = query,
                    onQueryChange = { query = it },
                    results = results,
                    favorites = favorites,
                    searching = searching,
                    error = error,
                    onSearch = ::searchRepositories,
                    onOpen = ::openRepository,
                    onToggleFavorite = ::toggleFavorite
                )
                AppTab.SAVED -> SavedScreen(
                    favorites = favorites,
                    onOpen = ::openRepository,
                    onToggleFavorite = ::toggleFavorite
                )
                AppTab.PREPARE -> PrepareScreen(
                    repository = selected,
                    inspection = inspection,
                    analyzing = analyzing,
                    downloading = downloading,
                    preparedMessage = preparedMessage,
                    error = error,
                    onAnalyze = ::analyzeSelected,
                    onPrepareFiles = ::prepareSelectedFiles
                )
                AppTab.RUN -> RunScreen(repository = selected, inspection = inspection)
            }
        }
    }
}

@Composable
private fun ExploreScreen(
    query: String,
    onQueryChange: (String) -> Unit,
    results: List<GitHubRepository>,
    favorites: List<GitHubRepository>,
    searching: Boolean,
    error: String?,
    onSearch: () -> Unit,
    onOpen: (GitHubRepository) -> Unit,
    onToggleFavorite: (GitHubRepository) -> Unit
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text("Encuentra tu próxima herramienta", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(
            "Busca proyectos públicos de GitHub por nombre, función o tecnología.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                label = { Text("Ej. editor de vídeo, Python, IA") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(onClick = onSearch, enabled = query.isNotBlank() && !searching) {
                Text(if (searching) "…" else "Buscar")
            }
        }
        if (error != null) {
            Spacer(Modifier.height(8.dp))
            Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(10.dp))
        if (results.isEmpty() && !searching) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Empieza con una búsqueda", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text("Los resultados se consultan directamente en GitHub. La aplicación no ejecuta nada al buscar.")
                    Spacer(Modifier.height(10.dp))
                    Text("Puedes guardar proyectos para revisarlos después.", color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(results, key = { it.id }) { repository ->
                RepositoryCard(
                    repository = repository,
                    saved = favorites.any { it.id == repository.id },
                    onOpen = { onOpen(repository) },
                    onToggleFavorite = { onToggleFavorite(repository) }
                )
            }
        }
    }
}

@Composable
private fun SavedScreen(
    favorites: List<GitHubRepository>,
    onOpen: (GitHubRepository) -> Unit,
    onToggleFavorite: (GitHubRepository) -> Unit
) {
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("Tus herramientas guardadas", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        if (favorites.isEmpty()) {
            Text("Todavía no has guardado proyectos. Usa la estrella en Explorar para crear tu biblioteca.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(favorites, key = { it.id }) { repository ->
                    RepositoryCard(
                        repository = repository,
                        saved = true,
                        onOpen = { onOpen(repository) },
                        onToggleFavorite = { onToggleFavorite(repository) }
                    )
                }
            }
        }
    }
}

@Composable
private fun RepositoryCard(
    repository: GitHubRepository,
    saved: Boolean,
    onOpen: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(repository.fullName, fontWeight = FontWeight.SemiBold)
                    Text(
                        repository.description.ifBlank { "Este proyecto no incluye descripción." },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onToggleFavorite) {
                    Text(if (saved) "★" else "☆")
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                listOfNotNull(repository.language, "★ " + repository.stars.toString()).joinToString("  ·  "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Text("Toca para revisar compatibilidad", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun PrepareScreen(
    repository: GitHubRepository?,
    inspection: RepositoryInspection?,
    analyzing: Boolean,
    downloading: Boolean,
    preparedMessage: String?,
    error: String?,
    onAnalyze: () -> Unit,
    onPrepareFiles: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Preparación inteligente", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        if (repository == null) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Elige primero un proyecto", fontWeight = FontWeight.SemiBold)
                    Text("Abre cualquier resultado de Explorar o de Guardadas para analizarlo.")
                }
            }
            DeviceCard()
            return@Column
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(repository.fullName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(repository.description.ifBlank { "Sin descripción" }, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                Text("Rama: " + repository.defaultBranch + "  ·  Lenguaje: " + (repository.language ?: "No declarado"))
                Spacer(Modifier.height(10.dp))
                Button(onClick = onAnalyze, enabled = !analyzing) {
                    Text(if (analyzing) "Analizando…" else "Analizar compatibilidad")
                }
            }
        }
        DeviceCard()
        if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
        if (preparedMessage != null) Text(preparedMessage, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
        if (inspection != null) {
            val report = inspection.report
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("Resultado del análisis", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(report.route, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    Text(report.confidence, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(report.summary, style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                    Text("Tecnologías y requisitos detectados", fontWeight = FontWeight.SemiBold)
                    Text(report.detected.ifEmpty { listOf("No se detectaron tecnologías reconocidas") }.joinToString(" · "))
                    Text("Commit inspeccionado: " + inspection.commitSha.take(12), style = MaterialTheme.typography.labelSmall)
                    if (inspection.analysisTruncated) {
                        Text("El árbol del repositorio llegó truncado; el análisis puede estar incompleto.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    if (inspection.assessment.blockers.isNotEmpty()) {
                        Text("Limitaciones", fontWeight = FontWeight.SemiBold)
                        Text(inspection.assessment.blockers.joinToString(" · ") { it.name.replace('_', ' ') })
                    }
                    if (inspection.project.risks.isNotEmpty()) {
                        Text("Señales para revisar", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
                        Text(inspection.project.risks.joinToString(" · ") { it.name.replace('_', ' ') })
                    }
                }
            }
            val plan = InstallationPlanner.create(report)
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("Plan recomendado", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(plan.destination, color = MaterialTheme.colorScheme.primary)
                    Text(plan.availability, style = MaterialTheme.typography.bodySmall)
                    plan.steps.forEachIndexed { index, step ->
                        Text((index + 1).toString() + ". " + step, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(plan.explanation, style = MaterialTheme.typography.bodySmall)
                    Text("Siguiente paso: " + report.nextStep, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Button(onClick = onPrepareFiles, enabled = !downloading) {
                        Text(if (downloading) "Preparando archivos…" else "Descargar y preparar archivos")
                    }
                    Text("La preparación descarga el proyecto en el espacio privado y nunca ejecuta sus scripts.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun DeviceCard() {
    val context = LocalContext.current
    val device = remember(context) { DeviceProbe.inspect(context) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Este dispositivo", fontWeight = FontWeight.SemiBold)
            Text(device.manufacturer + " " + device.model)
            Text("Android " + device.androidRelease + " · API " + device.androidApi)
            Text(device.abis.take(3).joinToString(", ").ifBlank { "ABI no disponible" })
            Text(device.processorCount.toString() + " núcleos · RAM " +
                DeviceProbe.formatGb(device.availableRamGb) + " libres / " +
                DeviceProbe.formatGb(device.totalRamGb))
            Text("Almacenamiento libre: " + DeviceProbe.formatGb(device.availableStorageGb))
            Text("La disponibilidad de cada motor se verificará antes de instalarlo.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun RunScreen(
    repository: GitHubRepository?,
    inspection: RepositoryInspection?
) {
    val context = LocalContext.current
    var termuxStatus by remember { mutableStateOf(TermuxBridge.status(context)) }
    var confirmation by remember { mutableStateOf<TermuxCommandSpec?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    fun launchConfirmed(command: TermuxCommandSpec) {
        termuxStatus = TermuxBridge.status(context)
        if (!termuxStatus.installed) {
            notice = "Termux no está instalado. Instálalo desde su fuente oficial y vuelve aquí."
            return
        }
        if (!termuxStatus.runCommandPermissionGranted) {
            (context as? ComponentActivity)?.requestPermissions(
                arrayOf(TermuxBridge.RUN_COMMAND_PERMISSION),
                7301
            )
            notice = "Concede a GitHub Universal el permiso «Ejecutar comandos en Termux» en los ajustes de Android y vuelve a pulsar el botón."
            return
        }
        try {
            TermuxBridge.launch(context, command)
            notice = "Se envió la orden a Termux. Comprueba su terminal para ver el resultado; la app no da por hecho que el comando terminó correctamente."
            termuxStatus = TermuxBridge.status(context)
        } catch (exception: Exception) {
            notice = exception.message ?: "No se pudo iniciar Termux."
        }
    }

    val report = inspection?.report
    val projectTechnology = inspection?.project?.technologies.orEmpty()
    val primaryRuntime = when {
        projectTechnology.any { it.equals("Python", true) } -> "Python"
        projectTechnology.any { it.equals("Node.js", true) } -> "Node.js"
        projectTechnology.any { it.equals("JVM", true) } -> "Java"
        projectTechnology.any { it.equals("Go", true) } -> "Go"
        projectTechnology.any { it.equals("Rust", true) } -> "Rust"
        projectTechnology.any { it.equals("C/C++", true) } -> "C/C++"
        projectTechnology.any { it.equals("PHP", true) } -> "PHP"
        projectTechnology.any { it.equals("Ruby", true) } -> "Ruby"
        projectTechnology.any { it.equals("Perl", true) } -> "Perl"
        projectTechnology.any { it.equals("Lua", true) } -> "Lua"
        projectTechnology.any { it.equals("Shell", true) } -> "Shell"
        else -> null
    }
    val entrypoint = inspection?.project?.entrypointCandidates?.firstOrNull { path ->
        when {
            path.endsWith(".py", true) -> projectTechnology.any { it.equals("Python", true) }
            path.endsWith(".js", true) -> projectTechnology.any { it.equals("Node.js", true) }
            path.endsWith(".go", true) -> projectTechnology.any { it.equals("Go", true) }
            path.endsWith(".php", true) -> projectTechnology.any { it.equals("PHP", true) }
            path.endsWith(".rb", true) -> projectTechnology.any { it.equals("Ruby", true) }
            path.endsWith(".pl", true) -> projectTechnology.any { it.equals("Perl", true) }
            path.endsWith(".lua", true) -> projectTechnology.any { it.equals("Lua", true) }
            path.endsWith(".sh", true) || path.endsWith(".bash", true) -> projectTechnology.any { it.equals("Shell", true) }
            path.endsWith(".rs", true) -> projectTechnology.any { it.equals("Rust", true) }
            else -> false
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Centro de ejecución", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            "Elige un motor según los requisitos reales de cada herramienta. La aplicación no intentará abrir un programa incompatible como si fuera nativo de Android.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Motores disponibles y próximos", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                ExecutionEngineRegistry.catalog(termuxStatus).forEach { engine ->
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(engine.name, fontWeight = FontWeight.SemiBold)
                        Text(engine.status, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                        Text(engine.details, style = MaterialTheme.typography.bodySmall)
                    }
                    HorizontalDivider()
                }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Motor local ampliado: Termux", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "Permite usar lenguajes, compiladores y utilidades Linux en el teléfono. Es opcional: requiere Termux instalado y una autorización especial.",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    when {
                        !termuxStatus.installed -> "Estado: Termux no detectado"
                        !termuxStatus.runCommandPermissionGranted -> "Estado: falta conceder permiso"
                        else -> "Estado: conexión disponible; falta comprobar la configuración interna de Termux"
                    },
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
                TextButton(
                    onClick = {
                        val intent = if (termuxStatus.installed) {
                            context.packageManager.getLaunchIntentForPackage(TermuxBridge.PACKAGE_NAME)
                        } else {
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/termux/termux-app"))
                        }
                        if (intent != null) context.startActivity(intent)
                        else notice = "No se pudo abrir la página de Termux."
                    }
                ) {
                    Text(if (termuxStatus.installed) "Abrir Termux" else "Instalar Termux desde la fuente oficial")
                }
                Text(
                    "Configuración necesaria: en Termux crea o edita ~/.termux/termux.properties, añade allow-external-apps=true y ejecuta termux-reload-settings. Después, en Android concede a GitHub Universal el permiso «Ejecutar comandos en Termux».",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Importante: los comandos se ejecutan con los permisos disponibles para Termux. No concedas acceso root ni uses este puente con repositorios en los que no confíes.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        if (repository == null || inspection == null) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Selecciona primero una herramienta", fontWeight = FontWeight.SemiBold)
                    Text("Busca un repositorio en Explorar, abre Preparar y analiza su compatibilidad. Aquí aparecerán las acciones que sí correspondan a ese proyecto.")
                }
            }
        } else {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(repository.fullName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Ruta recomendada: " + inspection.report.route, color = MaterialTheme.colorScheme.primary)
                    Text("Versión: " + inspection.commitSha.take(12), style = MaterialTheme.typography.labelSmall)
                    Text(
                        "Tecnologías: " + inspection.project.technologies.ifEmpty { setOf("No identificadas") }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(
                        onClick = {
                            confirmation = TermuxCommandPlanner.prepareRepository(repository.fullName, inspection.commitSha)
                        },
                        enabled = termuxStatus.readyForCommands
                    ) {
                        Text("Preparar este proyecto en Termux")
                    }
                    if (primaryRuntime != null && primaryRuntime != "Shell") {
                        Button(
                            onClick = {
                                confirmation = TermuxCommandPlanner.installRuntime(primaryRuntime)
                            },
                            enabled = termuxStatus.readyForCommands
                        ) {
                            Text("Instalar motor " + primaryRuntime)
                        }
                    }
                    if (entrypoint != null) {
                        Button(
                            onClick = {
                                try {
                                    confirmation = TermuxCommandPlanner.runEntrypoint(
                                        repository.fullName,
                                        inspection.commitSha,
                                        entrypoint,
                                        inspection.project.technologies
                                    )
                                } catch (exception: Exception) {
                                    notice = exception.message
                                }
                            },
                            enabled = termuxStatus.readyForCommands
                        ) {
                            Text("Ejecutar " + entrypoint)
                        }
                    } else {
                        Text(
                            "No se detectó una entrada Python, Node.js o Go inequívoca. Este proyecto necesitará un plan de inicio específico; no se inventará un comando.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }

        if (notice != null) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text(notice ?: "", style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("Qué todavía necesita otros motores", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("Windows/macOS y programas con interfaz gráfica necesitan un PC. CUDA necesita una GPU/controladores compatibles. Docker completo, módulos de kernel y aislamiento fuerte no se consiguen con PRoot en Android.")
                Text("La siguiente capa será un agente para PC y un sandbox remoto con límites de CPU, RAM, red, tiempo y almacenamiento.", color = MaterialTheme.colorScheme.primary)
            }
        }
    }

    if (confirmation != null) {
        val selectedCommand = confirmation!!
        AlertDialog(
            onDismissRequest = { confirmation = null },
            title = { Text("Confirmar acción en Termux") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(selectedCommand.label, fontWeight = FontWeight.SemiBold)
                    Text("Ejecutable: " + selectedCommand.executablePath, style = MaterialTheme.typography.bodySmall)
                    Text("Argumentos: " + selectedCommand.arguments.joinToString(" "), style = MaterialTheme.typography.bodySmall)
                    Text("Carpeta: " + selectedCommand.workingDirectory, style = MaterialTheme.typography.bodySmall)
                    Text(selectedCommand.description, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "El código de terceros puede leer/escribir los archivos accesibles a Termux y usar su conexión de red. Solo continúa si confías en el repositorio.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmation = null
                    launchConfirmed(selectedCommand)
                }) { Text("Confirmar y abrir Termux") }
            },
            dismissButton = {
                TextButton(onClick = { confirmation = null }) { Text("Cancelar") }
            }
        )
    }
}
