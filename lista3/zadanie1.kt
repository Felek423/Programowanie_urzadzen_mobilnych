package com.example.lista1

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

enum class Status(val text: String) { WAITING("Oczekuje"), DOWNLOADING("Pobieranie"), DONE("Zakończono"), CANCELLED("Anulowano") }

data class FileItem(val id: Int, val name: String, val sizeMb: Int, val progress: Int = 0, val status: Status = Status.WAITING)
data class UiState(val files: List<FileItem>, val isDownloading: Boolean = false)
data class ToastEvent(val id: Int, val text: String)

class FileRepository {  
    fun getFiles() = listOf(
        FileItem(1, "Wyklad_4.pdf", 12),
        FileItem(2, "Android_SDK.zip", 850),
        FileItem(3, "Backup.tar", 320),
        FileItem(4, "Baza_Danych.sql", 45)
    )

    fun download(fileId: Int): Flow<Int> = flow {
        emit(0)
        for (p in listOf(25, 50, 75, 100)) {
            delay(1000)
            emit(p)
        }
    }
}

class DownloadViewModel(private val repo: FileRepository) : ViewModel() {
    private val _state = MutableStateFlow(UiState(repo.getFiles()))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<ToastEvent>(replay = 0, extraBufferCapacity = 0)
    val events: SharedFlow<ToastEvent> = _events.asSharedFlow()
    val subCount: StateFlow<Int> = _events.subscriptionCount

    private var job: Job? = null
    private var eventId = 0

    fun start(id: Int) {
        if (job?.isActive == true) return
        val name = _state.value.files.find { it.id == id }?.name ?: return

        updateFile(id, 0, Status.DOWNLOADING, true)
        sendEvent("Start: $name")

        job = viewModelScope.launch {
            repo.download(id).collect { p ->
                val done = p == 100
                updateFile(id, p, if (done) Status.DONE else Status.DOWNLOADING, !done)
                if (done) sendEvent("Zakończono: $name")
            }
        }.also { currentJob ->
            currentJob.invokeOnCompletion { cause ->
                if (cause is CancellationException) {
                    val file = _state.value.files.find { it.id == id }
                    if (file != null && file.status != Status.DONE) {
                        updateFile(id, file.progress, Status.CANCELLED, false)
                        sendEvent("Anulowano: $name (${file.progress}%)")
                    }
                }
            }
        }
    }

    fun cancel() { job?.cancel() }
    fun sendTest() = sendEvent("Test powiadomienia")

    private fun sendEvent(text: String) {
        val id = ++eventId
        viewModelScope.launch { _events.emit(ToastEvent(id, text)) }
    }

    private fun updateFile(id: Int, progress: Int, status: Status, active: Boolean) {
        _state.update { s ->
            s.copy(
                files = s.files.map { if (it.id == id) it.copy(progress = progress, status = status) else it },
                isDownloading = active
            )
        }
    }

    companion object {
        val Factory = viewModelFactory { initializer { DownloadViewModel(FileRepository()) } }
    }
}

private val BlueColorScheme = lightColorScheme(
    primary = Color(0xFF1565C0),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE3F2FD),
    onPrimaryContainer = Color(0xFF0D47A1),
    secondary = Color(0xFF0288D1),
    surface = Color(0xFFF5F9FF)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = BlueColorScheme) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val vm: DownloadViewModel = viewModel(factory = DownloadViewModel.Factory)
                    val state by vm.state.collectAsStateWithLifecycle()
                    val subs by vm.subCount.collectAsStateWithLifecycle()
                    AppScreen(state, subs, vm.events, vm::start, vm::cancel, vm::sendTest)
                }
            }
        }
    }
}

@Composable
fun AppScreen(
    state: UiState, subs: Int, events: SharedFlow<ToastEvent>,
    onStart: (Int) -> Unit, onCancel: () -> Unit, onTest: () -> Unit
) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onTest) { Text("Test powiadomienia") }
            Text("Odbiorcy: $subs", style = MaterialTheme.typography.titleMedium)
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReceiverBox("Odbiorca A", events, Modifier.weight(1f))
            ReceiverBox("Odbiorca B", events, Modifier.weight(1f))
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(state.files, key = { it.id }) { file ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "${file.name} (${file.sizeMb} MB) — ${file.status.text} ${file.progress}%",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        LinearProgressIndicator(
                            progress = { file.progress / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (file.status == Status.DOWNLOADING) {
                            OutlinedButton(onClick = onCancel) { Text("Anuluj") }
                        } else {
                            Button(onClick = { onStart(file.id) }, enabled = !state.isDownloading) {
                                Text(if (file.status == Status.WAITING) "Pobierz" else "Pobierz ponownie")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ReceiverBox(name: String, events: SharedFlow<ToastEvent>, modifier: Modifier = Modifier) {
    var joined by rememberSaveable { mutableStateOf(false) }
    var count by remember { mutableIntStateOf(0) }
    var last by remember { mutableStateOf<ToastEvent?>(null) }
    val owner = LocalLifecycleOwner.current

    LaunchedEffect(joined, owner) {
        if (joined) {
            owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                events.collect { count++; last = it }
            }
        }
    }

    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = if (joined) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
        )
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(onClick = { joined = !joined }, modifier = Modifier.fillMaxWidth()) {
                Text("$name: ${if (joined) "Opuść" else "Dołącz"}")
            }
            Text("Odebrano: $count", style = MaterialTheme.typography.bodyMedium)
            Text(
                text = last?.let { "#${it.id} ${it.text}" } ?: "-",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
