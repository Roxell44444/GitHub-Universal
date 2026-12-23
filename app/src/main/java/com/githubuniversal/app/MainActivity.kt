package com.githubuniversal.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.githubuniversal.app.analysis.InstallationPlanner
import com.githubuniversal.app.data.FavoriteStore
import com.githubuniversal.app.data.GitHubApi
import com.githubuniversal.app.data.GitHubRepository
import com.githubuniversal.app.data.RepositoryArchiveManager
import com.githubuniversal.app.data.RepositoryInspection
import com.githubuniversal.app.device.DeviceProbe
import com.githubuniversal.app.engines.TermuxBridge
import com.githubuniversal.app.engines.CommandArgumentParser
import com.githubuniversal.app.engines.TermuxCommandPlanner
import com.githubuniversal.app.engines.TermuxCommandSpec
import com.githubuniversal.app.engines.RemoteAgentArtifact
import com.githubuniversal.app.engines.RemoteDshStatus
import com.githubuniversal.app.engines.RemoteDshTask
import com.githubuniversal.app.engines.RemoteDshDiff
import com.githubuniversal.app.engines.RemoteAgentClient
import com.githubuniversal.app.engines.RemoteAgentConfig
import com.githubuniversal.app.engines.RemoteAgentConfigValidator
import com.githubuniversal.app.engines.RemoteAgentStore
import com.githubuniversal.app.engines.RemoteAgentJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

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
        tab = AppTab.RUN
        scope.launch {
            analyzing = true
            try {
                inspection = GitHubApi.inspectRepository(repository, DeviceProbe.inspect(context).abis.toSet())
            } catch (exception: Exception) {
                error = exception.message ?: "No se pudo preparar la herramienta."
            } finally {
                analyzing = false
            }
        }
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
                        Text("Busca · ejecuta · recibe resultados", style = MaterialTheme.typography.labelSmall)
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
                AppTab.RUN -> RunScreen(repository = selected, inspection = inspection, analyzing = analyzing)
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
            Text("Abrir y ejecutar esta herramienta", style = MaterialTheme.typography.labelSmall)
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
    inspection: RepositoryInspection?,
    analyzing: Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val initialRemoteConfig = remember(context) { RemoteAgentStore.load(context) }

    var termuxStatus by remember { mutableStateOf(TermuxBridge.status(context)) }
    var confirmation by remember { mutableStateOf<TermuxCommandSpec?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    var remoteEndpoint by rememberSaveable { mutableStateOf(initialRemoteConfig?.endpoint.orEmpty()) }
    var remoteFingerprint by rememberSaveable { mutableStateOf(initialRemoteConfig?.certificateFingerprint.orEmpty()) }
    var remoteToken by remember { mutableStateOf(initialRemoteConfig?.token.orEmpty()) }
    var remoteConfig by remember { mutableStateOf<RemoteAgentConfig?>(initialRemoteConfig) }
    var remoteConnected by remember { mutableStateOf(false) }
    var remoteBusy by remember { mutableStateOf(false) }
    var remoteMessage by remember { mutableStateOf<String?>(null) }
    var remoteArguments by rememberSaveable { mutableStateOf("") }
    var remoteAllowNetwork by rememberSaveable { mutableStateOf(false) }
    var remoteInstallDependencies by rememberSaveable { mutableStateOf(false) }
    var remoteConfirmation by remember { mutableStateOf(false) }
    var remoteJob by remember { mutableStateOf<RemoteAgentJob?>(null) }
    var remoteArtifacts by remember { mutableStateOf(emptyList<RemoteAgentArtifact>()) }
    var remoteArtifactsTruncated by remember { mutableStateOf(false) }
    var pendingArtifact by remember { mutableStateOf<RemoteAgentArtifact?>(null) }
    var dshStatus by remember { mutableStateOf<RemoteDshStatus?>(null) }
    var dshTask by remember { mutableStateOf<RemoteDshTask?>(null) }
    var dshDiff by remember { mutableStateOf<RemoteDshDiff?>(null) }
    var dshPrompt by rememberSaveable { mutableStateOf("Analiza este repositorio, identifica mejoras importantes y realiza una mejora concreta y segura. Ejecuta pruebas disponibles y explica los cambios. No añadas secretos ni hagas push o commits.") }
    var dshBusy by remember { mutableStateOf(false) }
    var dshMessage by remember { mutableStateOf<String?>(null) }
    var dshConfirmation by remember { mutableStateOf(false) }
    var dshPublishConfirmation by remember { mutableStateOf(false) }
    var dshPublishedUrl by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(remoteConfig, remoteJob?.id) {
        val config = remoteConfig
        val initialJob = remoteJob
        if (config != null && initialJob != null &&
            initialJob.status in setOf("queued", "preparing", "running")
        ) {
            var continuePolling = true
            while (continuePolling) {
                delay(2000)
                try {
                    val latest = RemoteAgentClient.getJob(config, initialJob.id)
                    remoteJob = latest
                    if (latest.status in setOf("completed", "failed", "cancelled")) {
                        val result = RemoteAgentClient.listArtifacts(config, latest.id)
                        remoteArtifacts = result.artifacts
                        remoteArtifactsTruncated = result.truncated
                        remoteMessage = when {
                            result.error != null -> result.error
                            result.artifacts.isEmpty() -> "Ejecución terminada. No se generaron archivos nuevos."
                            else -> "Ejecución terminada. Se recibieron " + result.artifacts.size + " archivos."
                        }
                        continuePolling = false
                    }
                } catch (exception: Exception) {
                    remoteMessage = exception.message ?: "Se perdió la conexión al consultar el resultado."
                    continuePolling = false
                }
            }
        }
    }

    LaunchedEffect(dshTask?.id, dshTask?.status, remoteConfig) {
        val config = remoteConfig
        val initialTask = dshTask
        if (config != null && initialTask != null &&
            initialTask.status in setOf("queued", "preparing", "running")
        ) {
            var continuePolling = true
            while (continuePolling) {
                delay(2500)
                try {
                    val latest = RemoteAgentClient.getDshTask(config, initialTask.id)
                    dshTask = latest
                    continuePolling = latest.status in setOf("queued", "preparing", "running")
                } catch (exception: Exception) {
                    dshMessage = exception.message ?: "Se perdió la conexión con DeepSeek Harness."
                    continuePolling = false
                }
            }
        }
    }

    val artifactSaveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val artifact = pendingArtifact
        val config = remoteConfig
        val job = remoteJob
        pendingArtifact = null
        if (uri != null && artifact != null && config != null && job != null) {
            scope.launch {
                remoteBusy = true
                remoteMessage = null
                try {
                    val output = context.contentResolver.openOutputStream(uri, "w")
                        ?: throw IllegalStateException("Android no pudo abrir el destino seleccionado.")
                    val bytes = output.use {
                        RemoteAgentClient.downloadArtifact(config, job.id, artifact, it)
                    }
                    remoteMessage = "Archivo guardado y verificado: " + artifact.path +
                        " (" + (bytes / 1024L) + " KiB)."
                } catch (exception: Exception) {
                    remoteMessage = exception.message ?: "No se pudo guardar el archivo."
                } finally {
                    remoteBusy = false
                }
            }
        }
    }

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

    fun saveAndTestRemoteAgent() {
        scope.launch {
            remoteBusy = true
            remoteMessage = null
            try {
                val config = RemoteAgentConfigValidator.create(
                    remoteEndpoint, remoteFingerprint, remoteToken
                )
                RemoteAgentStore.save(context, config)
                val health = RemoteAgentClient.health(config)
                check(health.ok) { "El agente del PC no respondió correctamente." }
                remoteConfig = config
                dshStatus = runCatching { RemoteAgentClient.dshStatus(config) }.getOrNull()
                remoteConnected = true
                remoteEndpoint = config.endpoint
                remoteFingerprint = config.certificateFingerprint
                remoteMessage = "Conectado a " + health.name + " " + health.version
            } catch (exception: Exception) {
                remoteConnected = false
                remoteConfig = null
                remoteMessage = exception.message ?: "No se pudo conectar con el PC."
            } finally {
                remoteBusy = false
            }
        }
    }

    fun refreshRemoteArtifacts() {
        val config = remoteConfig ?: return
        val job = remoteJob ?: return
        scope.launch {
            remoteBusy = true
            remoteMessage = null
            try {
                val result = RemoteAgentClient.listArtifacts(config, job.id)
                remoteArtifacts = result.artifacts
                remoteArtifactsTruncated = result.truncated
                remoteMessage = when {
                    result.error != null -> result.error
                    result.artifacts.isEmpty() -> "Este trabajo no generó archivos nuevos o modificados."
                    else -> "Se encontraron " + result.artifacts.size + " archivos generados."
                }
            } catch (exception: Exception) {
                remoteMessage = exception.message ?: "No se pudo consultar la lista de archivos."
            } finally {
                remoteBusy = false
            }
        }
    }

    fun submitRemoteJob() {
        val config = remoteConfig ?: return
        val selectedRepository = repository ?: return
        val selectedInspection = inspection ?: return
        scope.launch {
            remoteBusy = true
            remoteMessage = null
            try {
                val job = RemoteAgentClient.submitJob(
                    config = config,
                    repo = selectedRepository.fullName,
                    commitSha = selectedInspection.commitSha,
                    runtime = "auto",
                    entrypoint = "AUTO",
                    args = CommandArgumentParser.parse(remoteArguments),
                    allowNetwork = remoteAllowNetwork,
                    installDependencies = remoteInstallDependencies
                )
                remoteJob = job
                remoteArtifacts = emptyList()
                remoteArtifactsTruncated = false
                remoteMessage = "Trabajo enviado al PC. Estado: " + job.status
            } catch (exception: Exception) {
                remoteMessage = exception.message ?: "No se pudo enviar el trabajo al PC."
            } finally {
                remoteBusy = false
            }
        }
    }

    fun submitDeepSeekTask() {
        val config = remoteConfig ?: return
        val selectedRepository = repository ?: return
        val selectedInspection = inspection ?: return
        scope.launch {
            dshBusy = true
            dshMessage = null
            try {
                val task = RemoteAgentClient.submitDshTask(
                    config, selectedRepository.fullName, selectedInspection.commitSha, dshPrompt
                )
                dshTask = task
                dshDiff = null
                dshPublishedUrl = null
                dshMessage = "Tarea enviada a DeepSeek Harness en el PC."
            } catch (exception: Exception) {
                dshMessage = exception.message ?: "No se pudo enviar la tarea a DeepSeek."
            } finally {
                dshBusy = false
            }
        }
    }

    fun decideDeepSeekApproval(taskId: String, approvalId: String, approved: Boolean) {
        val config = remoteConfig ?: return
        scope.launch {
            dshBusy = true
            try {
                RemoteAgentClient.decideDshApproval(config, taskId, approvalId, approved)
                dshTask = RemoteAgentClient.getDshTask(config, taskId)
                dshMessage = if (approved) "Operación autorizada una sola vez." else "Operación rechazada."
            } catch (exception: Exception) {
                dshMessage = exception.message ?: "No se pudo registrar la decisión."
            } finally {
                dshBusy = false
            }
        }
    }

    fun cancelDeepSeekTask() {
        val config = remoteConfig ?: return
        val task = dshTask ?: return
        scope.launch {
            dshBusy = true
            try {
                dshTask = RemoteAgentClient.cancelDshTask(config, task.id)
                dshMessage = "Se solicitó cancelar la tarea de DeepSeek."
            } catch (exception: Exception) {
                dshMessage = exception.message ?: "No se pudo cancelar la tarea."
            } finally {
                dshBusy = false
            }
        }
    }

    fun loadDeepSeekDiff() {
        val config = remoteConfig ?: return
        val task = dshTask ?: return
        scope.launch {
            dshBusy = true
            try {
                dshDiff = RemoteAgentClient.getDshDiff(config, task.id)
            } catch (exception: Exception) {
                dshMessage = exception.message ?: "No se pudo obtener el diff de DeepSeek."
            } finally {
                dshBusy = false
            }
        }
    }

    fun publishDeepSeekTask() {
        val config = remoteConfig ?: return
        val task = dshTask ?: return
        scope.launch {
            dshBusy = true
            dshMessage = null
            try {
                val result = RemoteAgentClient.publishDshTask(config, task.id)
                dshPublishedUrl = result.optString("url").takeUnless { it.isBlank() || it == "null" }
                dshMessage = "Cambios publicados en la rama " + result.optString("branch") + ". Ya se pueden revisar desde GitHub."
            } catch (exception: Exception) {
                dshMessage = exception.message ?: "No se pudieron publicar los cambios."
            } finally {
                dshBusy = false
            }
        }
    }

    fun executeAutomatically() {
        val selectedRepository = repository ?: return
        val selectedInspection = inspection ?: return
        val parsedArguments = try {
            CommandArgumentParser.parse(remoteArguments)
        } catch (exception: Exception) {
            notice = exception.message ?: "Los parámetros no tienen un formato válido."
            return
        }

        if (remoteConnected && remoteConfig != null) {
            remoteConfirmation = true
        } else if (termuxStatus.readyForCommands) {
            try {
                confirmation = TermuxCommandPlanner.runRepositoryAutomatically(
                    selectedRepository.fullName,
                    selectedInspection.commitSha,
                    parsedArguments
                )
            } catch (exception: Exception) {
                notice = exception.message ?: "No se pudo preparar la ejecución local."
            }
        } else {
            notice = "Conecta un PC con el agente de GitHub Universal o instala Termux y concede el permiso de ejecución para iniciar esta herramienta."
        }
    }

    fun refreshRemoteJob(cancel: Boolean = false) {
        val config = remoteConfig ?: return
        val currentJob = remoteJob ?: return
        scope.launch {
            remoteBusy = true
            try {
                remoteJob = if (cancel) {
                    RemoteAgentClient.cancelJob(config, currentJob.id)
                } else {
                    RemoteAgentClient.getJob(config, currentJob.id)
                }
                remoteMessage = "Estado remoto: " + (remoteJob?.status ?: "desconocido")
            } catch (exception: Exception) {
                remoteMessage = exception.message ?: "No se pudo actualizar el trabajo remoto."
            } finally {
                remoteBusy = false
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Ejecuta tus herramientas", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            "Selecciona un proyecto y pulsa Ejecutar. La aplicación detectará internamente cómo iniciarlo y usará el PC conectado o Termux cuando corresponda.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Text("Ejecución automática", fontWeight = FontWeight.SemiBold)
                Text("El motor y el punto de inicio se seleccionan en el dispositivo que ejecuta el proyecto. No tienes que elegir lenguajes ni comandos.")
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
                    "Configuración: en Termux añade allow-external-apps=true a ~/.termux/termux.properties y ejecuta termux-reload-settings. Después concede a GitHub Universal el permiso «Ejecutar comandos en Termux».",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Los comandos usan los permisos disponibles para Termux. No concedas acceso root ni lo uses con repositorios en los que no confíes.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Conectar un PC propio", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "Instala el agente gratuito que está en la carpeta pc-agent del repositorio GitHub Universal. En el PC ejecuta npm start; aparecerán la dirección HTTPS, la huella SHA-256 y el token de emparejamiento.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = remoteEndpoint,
                    onValueChange = { remoteEndpoint = it; remoteConnected = false },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Dirección HTTPS del PC") },
                    placeholder = { Text("https://192.168.1.20:47831") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = remoteFingerprint,
                    onValueChange = { remoteFingerprint = it; remoteConnected = false },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Huella SHA-256 del certificado") },
                    placeholder = { Text("64 caracteres hexadecimales") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = remoteToken,
                    onValueChange = { remoteToken = it; remoteConnected = false },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Token de emparejamiento") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
                Button(onClick = ::saveAndTestRemoteAgent, enabled = !remoteBusy) {
                    Text(if (remoteBusy) "Conectando…" else "Guardar y probar conexión")
                }
                if (remoteConnected) {
                    Text("PC conectado", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                }
                if (remoteMessage != null) {
                    Text(remoteMessage ?: "", style = MaterialTheme.typography.bodySmall,
                        color = if (remoteConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                }
                Text(
                    "Usa solo una LAN o VPN privada. No abras ni reenvíes el puerto del agente a internet. La huella del certificado se comprueba antes de enviar el token.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        if (remoteConnected && remoteConfig != null) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("DeepSeek Harness · agente de programación", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        dshStatus?.message ?: "El agente está conectado, pero no se pudo consultar el estado de DeepSeek. Actualiza el agente PC y comprueba su configuración.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (dshStatus?.taskExecutionAvailable == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (dshStatus?.publishingAvailable != true) {
                        Text(
                            "Publicación en GitHub desactivada: configura GHU_GITHUB_TOKEN en el PC con permiso Contents: Read and write. No introduzcas ese token en la app ni en DeepSeek.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    OutlinedTextField(
                        value = dshPrompt,
                        onValueChange = { dshPrompt = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Instrucción para DeepSeek") },
                        minLines = 3,
                        maxLines = 6
                    )
                    Button(
                        onClick = { dshConfirmation = true },
                        enabled = dshStatus?.taskExecutionAvailable == true &&
                            repository != null && inspection != null && !dshBusy &&
                            dshTask?.status !in setOf<String?>("queued", "preparing", "running")
                    ) {
                        Text(if (dshBusy) "Procesando…" else "Enviar tarea a DeepSeek")
                    }
                    if (dshTask != null) {
                        val task = dshTask!!
                        HorizontalDivider()
                        Text("Tarea " + task.id.take(8) + " · " + task.status, fontWeight = FontWeight.SemiBold)
                        Text("Eventos recibidos: " + task.eventCount + (task.lastEvent?.let { " · " + it } ?: ""),
                            style = MaterialTheme.typography.labelSmall)
                        if (!task.supportsInteractiveApprovals) {
                            Text(
                                "Esta versión publicada del SDK no ofrece aprobación interactiva desde Android. Las operaciones que necesiten permiso se rechazarán; las acciones permitidas por workspace-write podrán continuar.",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        if (task.error != null) {
                            Text(task.error ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        if (task.finalResponse.isNotBlank()) {
                            Text("Respuesta de DeepSeek", fontWeight = FontWeight.SemiBold)
                            Text(task.finalResponse.take(8000), style = MaterialTheme.typography.bodySmall)
                        }
                        task.pendingApprovals.forEach { approval ->
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text("Solicitud de permiso: " + approval.toolName, fontWeight = FontWeight.SemiBold)
                                    if (approval.reason.isNotBlank()) {
                                        Text(approval.reason, style = MaterialTheme.typography.bodySmall)
                                    }
                                    Text(
                                        "Permitir concede solo esta operación. Si la rechazas o no respondes en 2 minutos, se deniega.",
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(
                                            onClick = { decideDeepSeekApproval(task.id, approval.id, true) },
                                            enabled = !dshBusy
                                        ) { Text("Permitir una vez") }
                                        TextButton(
                                            onClick = { decideDeepSeekApproval(task.id, approval.id, false) },
                                            enabled = !dshBusy
                                        ) { Text("Rechazar") }
                                    }
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                onClick = ::loadDeepSeekDiff,
                                enabled = !dshBusy && task.status in setOf("completed", "failed", "cancelled")
                            ) { Text("Revisar cambios") }
                            if (task.status in setOf("queued", "preparing", "running")) {
                                TextButton(onClick = ::cancelDeepSeekTask, enabled = !dshBusy) { Text("Cancelar") }
                            } else if (task.status == "completed" && dshStatus?.publishingAvailable == true && dshPublishedUrl == null) {
                                TextButton(onClick = { dshPublishConfirmation = true }, enabled = !dshBusy) { Text("Publicar rama para revisión") }
                            }
                        }
                        if (dshPublishedUrl != null) {
                            Text("Rama publicada: " + dshPublishedUrl, color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.bodySmall)
                        }
                        if (dshDiff != null) {
                            Text("Archivos modificados", fontWeight = FontWeight.SemiBold)
                            if (dshDiff!!.status.isNotBlank()) {
                                Text(dshDiff!!.status.take(8000), style = MaterialTheme.typography.bodySmall)
                            }
                            if (dshDiff!!.diff.isNotBlank()) {
                                Text("Diff (archivos versionados)", fontWeight = FontWeight.SemiBold)
                                Text(dshDiff!!.diff.take(12000), style = MaterialTheme.typography.bodySmall)
                            }
                            if (dshDiff!!.newFiles.isNotEmpty()) {
                                Text("Archivos nuevos", fontWeight = FontWeight.SemiBold)
                                dshDiff!!.newFiles.forEach { file ->
                                    Text(file.path, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                    when {
                                        file.binary -> Text("Archivo binario · " + file.size + " bytes", style = MaterialTheme.typography.bodySmall)
                                        file.content != null -> Text(file.content.take(2500), style = MaterialTheme.typography.bodySmall)
                                        else -> Text("Contenido no disponible.", style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (file.truncated) {
                                        Text("Vista previa limitada por seguridad.", color = MaterialTheme.colorScheme.error,
                                            style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                            if (dshDiff!!.error != null) {
                                Text(dshDiff!!.error ?: "", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    if (dshMessage != null) {
                        Text(dshMessage ?: "", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        "DeepSeek trabaja en una copia temporal. Solo se publica en GitHub cuando confirmas; se crea una rama separada, nunca se modifica main ni se fusiona automáticamente.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        if (repository == null || inspection == null) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(if (analyzing) "Preparando la herramienta…" else "Selecciona una herramienta", fontWeight = FontWeight.SemiBold)
                    Text(if (analyzing) "Estamos fijando una versión exacta del repositorio antes de ejecutar." else "Busca cualquier repositorio en Explorar o selecciónalo desde Guardadas.")
                }
            }
        } else {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(repository.fullName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Versión fijada: " + inspection.commitSha.take(12), style = MaterialTheme.typography.labelSmall)
                    Text("La aplicación intentará ejecutar el proyecto automáticamente; no necesitas seleccionar el lenguaje ni el archivo de inicio.")
                    OutlinedTextField(
                        value = remoteArguments,
                        onValueChange = { remoteArguments = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Parámetros opcionales") },
                        placeholder = { Text("--help --config \"archivo de configuración.json\"") },
                        supportingText = { Text("Se enviarán como argumentos separados, no como comandos de consola.") },
                        minLines = 1,
                        maxLines = 3
                    )
                    Text(
                        when {
                            remoteConnected -> "Se ejecutará en el PC conectado."
                            termuxStatus.readyForCommands -> "Se ejecutará en este teléfono."
                            else -> "Conecta un PC o prepara Termux para ejecutar."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = ::executeAutomatically,
                        enabled = !remoteBusy && !analyzing
                    ) {
                        Text(if (remoteBusy) "Preparando ejecución…" else "Ejecutar herramienta")
                    }

                    if (remoteConnected) {
                        HorizontalDivider()
                        Text("Ejecución en el PC", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Inicio automático: el PC detectará el manifiesto, preparará el entorno elegido y ejecutará el punto de inicio del proyecto.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Checkbox(
                                checked = remoteAllowNetwork,
                                onCheckedChange = {
                                    remoteAllowNetwork = it
                                    if (!it) remoteInstallDependencies = false
                                }
                            )
                            Column(Modifier.weight(1f)) {
                                Text("Permitir acceso a internet al proceso", fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Desactivado por defecto. Al activarlo, el código dentro del contenedor podrá conectarse a la red.",
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Checkbox(
                                checked = remoteInstallDependencies,
                                enabled = remoteAllowNetwork,
                                onCheckedChange = { remoteInstallDependencies = it }
                            )
                            Column(Modifier.weight(1f)) {
                                Text("Preparar dependencias detectadas", fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Instalación automática disponible para los gestores de paquetes que tengan adaptador. Requiere red autorizada y puede ejecutar código de construcción dentro del contenedor.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (remoteJob != null) {
                            Text("Trabajo: " + remoteJob!!.id.take(8) + " · " + remoteJob!!.status,
                                color = MaterialTheme.colorScheme.primary)
                            if (remoteJob!!.stdout.isNotBlank()) {
                                Text("Salida:\n" + remoteJob!!.stdout.take(2500), style = MaterialTheme.typography.bodySmall)
                            }
                            if (remoteJob!!.stderr.isNotBlank()) {
                                Text("Errores:\n" + remoteJob!!.stderr.take(2000), color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            if (remoteJob!!.error != null) {
                                Text(remoteJob!!.error ?: "", color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton(onClick = ::refreshRemoteArtifacts, enabled = !remoteBusy) {
                                Text(if (remoteBusy) "Consultando…" else "Ver archivos generados")
                            }
                            if (remoteArtifactsTruncated) {
                                Text(
                                    "La salida superó los límites de transferencia; se muestran solo los primeros archivos permitidos.",
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            remoteArtifacts.forEach { artifact ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(artifact.path, style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold)
                                        Text(
                                            (artifact.size / 1024L).toString() + " KiB · SHA-256 " + artifact.sha256.take(12),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            pendingArtifact = artifact
                                            val safeName = artifact.path.substringAfterLast('/')
                                                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                                                .ifBlank { "artifact.bin" }
                                            artifactSaveLauncher.launch(safeName)
                                        },
                                        enabled = !remoteBusy
                                    ) {
                                        Text("Guardar")
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { refreshRemoteJob() }, enabled = !remoteBusy) {
                                    Text("Actualizar")
                                }
                                TextButton(onClick = { refreshRemoteJob(cancel = true) }, enabled = !remoteBusy) {
                                    Text("Cancelar trabajo")
                                }
                            }
                        }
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

    if (dshConfirmation) {
        AlertDialog(
            onDismissRequest = { dshConfirmation = false },
            title = { Text("Confirmar tarea de DeepSeek") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(repository?.fullName ?: "", fontWeight = FontWeight.SemiBold)
                    Text("Commit: " + (inspection?.commitSha ?: "").take(12))
                    Text("DeepSeek trabajará en una copia temporal y la política workspace-write restringirá las escrituras al workspace. Las operaciones que requieran permiso se mostrarán para aprobación individual.")
                    Text("Importante: esta política no garantiza aislamiento de lecturas, red o procesos en todos los sistemas. Usa solo un PC/cuenta de prueba sin archivos personales ni credenciales; no lo habilites en tu cuenta habitual para repositorios no confiables. El PC no hará push, commit ni merge.",
                        color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    dshConfirmation = false
                    submitDeepSeekTask()
                }) { Text("Confirmar y enviar") }
            },
            dismissButton = {
                TextButton(onClick = { dshConfirmation = false }) { Text("Cancelar") }
            }
        )
    }

    if (dshPublishConfirmation) {
        AlertDialog(
            onDismissRequest = { dshPublishConfirmation = false },
            title = { Text("Publicar cambios en GitHub") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Se creará una rama nueva en el repositorio público " + (dshTask?.repo ?: "") + ".")
                    Text("Se enviarán los archivos modificados por DeepSeek para que puedan revisarse desde ChatGPT y GitHub.")
                    Text("No se modifica main ni se fusiona nada. Comprueba que el código no contiene contraseñas, claves, tokens, datos privados ni archivos sensibles. La publicación es visible públicamente.",
                        color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    dshPublishConfirmation = false
                    publishDeepSeekTask()
                }) { Text("Publicar rama") }
            },
            dismissButton = {
                TextButton(onClick = { dshPublishConfirmation = false }) { Text("Cancelar") }
            }
        )
    }

    if (remoteConfirmation) {
        AlertDialog(
            onDismissRequest = { remoteConfirmation = false },
            title = { Text("Confirmar ejecución en tu PC") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(repository?.fullName ?: "", fontWeight = FontWeight.SemiBold)
                    Text("Commit: " + (inspection?.commitSha ?: "").take(12))
                    Text("Modo: detección automática del proyecto y ejecución en el PC.")
                    Text("Parámetros: " + remoteArguments.ifBlank { "ninguno" })
                    Text("Red: " + if (remoteAllowNetwork) "permitida" else "desactivada")
                    Text("Instalar dependencias: " + if (remoteInstallDependencies) "sí" else "no")
                    Text("Límites iniciales: 5 minutos, 1 GB de RAM y 1 CPU.")
                    Text(
                        "El contenedor monta el código fuente en solo lectura, sin capacidades Linux y sin red salvo que la permitas. Aun así, ningún contenedor ofrece protección absoluta frente a todos los fallos del kernel o Docker.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    remoteConfirmation = false
                    submitRemoteJob()
                }) { Text("Confirmar y ejecutar") }
            },
            dismissButton = {
                TextButton(onClick = { remoteConfirmation = false }) { Text("Cancelar") }
            }
        )
    }
}
