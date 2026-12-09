package co.gapfinder.mobile.screens.pairing

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import co.gapfinder.mobile.data.BondRepository
import co.gapfinder.mobile.data.MemberRepository
import co.gapfinder.mobile.data.VisibilityRepository
import co.gapfinder.mobile.data.local.VisibilityStore
import co.gapfinder.mobile.data.outbox.VisibilityCouriers
import co.gapfinder.mobile.domain.Visibility
import co.gapfinder.mobile.domain.VisibilityState
import co.gapfinder.mobile.foundation.Connectivity
import co.gapfinder.mobile.foundation.SessionVault
import co.gapfinder.mobile.foundation.rememberOnline
import co.gapfinder.mobile.foundation.userText
import co.gapfinder.mobile.ui.kit.InkHeader
import co.gapfinder.mobile.ui.kit.OfflineNote
import co.gapfinder.mobile.ui.kit.inkTap
import co.gapfinder.mobile.ui.kit.lastUpdatedText
import co.gapfinder.mobile.ui.nav.Toaster
import co.gapfinder.mobile.ui.theme.Palette
import co.gapfinder.mobile.ui.theme.Typo
import co.gapfinder.mobile.ui.theme.fade
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.LocalDateTime

private const val TAG = "VisibilityPage"

/** Lo que la pantalla sabe de quién puede ver al estudiante (para la vista previa de cada opción). */
private data class Audience(val friends: Int?, val career: String?)

/**
 * "Who can find me" (Sprint 4, Nicolás Godoy): el estudiante elige quién puede encontrarlo como candidato de
 * match (todos, su carrera y sus amigos, o solo sus amigos). Es lo que el Sprint 1 llamó "visibility options"
 * (PAS 8 y escenario funcional 6) y responde la BQ 20 del Sprint 1 #9. Se abre con el ojo del encabezado de Match.
 */
@Composable
fun VisibilityPage() {
    val me = remember { SessionVault.memberIdNow() }
    var state by remember { mutableStateOf<VisibilityState?>(null) }
    var audience by remember { mutableStateOf(Audience(null, null)) }
    var fault by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    val online by rememberOnline()
    val scope = rememberCoroutineScope()

    LaunchedEffect(online, reload) {
        val id = me ?: return@LaunchedEffect
        // Estrategia: local storage. Lo guardado en el teléfono se ve al instante, también sin red
        val local = VisibilityStore.read(id)
        local?.let { state = it }
        // Un cambio que todavía no llegó al backend manda sobre lo del backend: con red se intenta mandar ya
        if (local != null && local.pendingSync) {
            if (online) state = pushPending(id, local)
            return@LaunchedEffect
        }
        // Estrategia: caching. Si se pidió hace menos de 10 min no se vuelve a la red
        VisibilityRepository.cached(id)?.let { cached ->
            state = cached
            if (audience.friends != null) return@LaunchedEffect
        }
        if (!online) {
            if (state == null) state = VisibilityState(Visibility.Everyone, null)
            return@LaunchedEffect
        }
        try {
            // Estrategia: multithreading. La opción, los amigos y la carrera se piden en paralelo
            val (server, friends, career) = coroutineScope {
                val server = async { VisibilityRepository.fetch(id) }
                val friends = async { quietly { BondRepository.friendsOf(id).size } }
                val career = async { quietly { MemberRepository.byId(id).career } }
                Triple(server.await(), friends.await(), career.await())
            }
            VisibilityStore.save(id, server)
            state = server
            audience = Audience(friends, career)
            fault = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Couldn't load the visibility: $e")
            if (state == null) fault = e.userText()
        }
    }

    // Cambia la opción: primero en el teléfono (se ve al instante), después en el backend o en la cola
    fun choose(option: Visibility) {
        val id = me ?: return
        val current = state
        if (saving || current?.option == option) return
        val changed = VisibilityState(option, LocalDateTime.now(), pendingSync = true)
        VisibilityStore.save(id, changed)
        VisibilityRepository.forget(id)
        state = changed
        scope.launch {
            saving = true
            try {
                if (!Connectivity.isOnline()) {
                    VisibilityCouriers.enqueueSync(id)
                    Toaster.show("No connection: your visibility will be updated when you're back online", background = Palette.Teal)
                    return@launch
                }
                try {
                    val server = VisibilityRepository.push(id, option, changed.changedAt!!)
                    VisibilityStore.save(id, server)
                    state = server
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    // La red se cayó a mitad del envío: queda en la cola
                    VisibilityCouriers.enqueueSync(id)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // El backend lo rechazó: se vuelve a la opción anterior
                Toaster.show(e.userText(), background = Palette.Coral)
                current?.let { VisibilityStore.save(id, it.copy(pendingSync = false)); state = it }
            } finally {
                saving = false
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Palette.Fog)) {
        InkHeader(title = "Who can find me", subtitle = "Choose who sees you as a match")
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(20.dp),
        ) {
            val current = state
            when {
                current == null && fault != null -> Text(
                    fault.orEmpty(),
                    style = Typo.paragraph().copy(fontSize = 14.sp, color = Palette.Ink.fade(0.6f)),
                )
                current == null -> Box(Modifier.fillMaxWidth().padding(top = 40.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(32.dp))
                }
                else -> {
                    if (current.pendingSync) {
                        OfflineNote(
                            if (online) "Saving your choice…"
                            else "No connection · your choice is saved on this phone and will be sent when you're back online",
                        )
                        Spacer(Modifier.height(16.dp))
                    } else if (!online) {
                        OfflineNote("No connection · showing your saved choice")
                        Spacer(Modifier.height(16.dp))
                    }

                    Text(
                        "Your friends can always find you. These options change what other students see when they look for a match during the same gap.",
                        style = Typo.paragraph().copy(fontSize = 14.sp, color = Palette.Ink.fade(0.65f)),
                    )
                    Spacer(Modifier.height(18.dp))

                    Visibility.entries.forEach { option ->
                        OptionCard(
                            option = option,
                            selected = current.option == option,
                            preview = previewOf(option, audience),
                            enabled = !saving,
                        ) { choose(option) }
                        Spacer(Modifier.height(12.dp))
                    }

                    current.changedAt?.let { moment ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            if (current.pendingSync) "Changed ${clockText(moment)} · not synced yet" else "${lastUpdatedText(moment)} · synced",
                            style = Typo.paragraph().copy(fontSize = 12.sp, color = Palette.Ink.fade(0.45f)),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Manda un cambio que quedó guardado solo en el teléfono. Si la red falla a mitad, queda en la cola.
 * Devuelve lo que hay que mostrar: lo que quedó en el backend o, si no se pudo, lo guardado.
 */
private suspend fun pushPending(memberId: Int, local: VisibilityState): VisibilityState {
    return try {
        val server = VisibilityRepository.push(memberId, local.option, local.changedAt ?: LocalDateTime.now())
        VisibilityStore.save(memberId, server)
        server
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        VisibilityCouriers.enqueueSync(memberId)
        local
    } catch (e: Exception) {
        Log.d(TAG, "Couldn't send the pending visibility: $e")
        local
    }
}

/** Corre [block] y devuelve null si falla (para los datos de la vista previa, que no son indispensables). */
private suspend fun <T> quietly(block: suspend () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    null
}

/** Quién vería al estudiante con cada opción, con los datos que ya se conocen. */
private fun previewOf(option: Visibility, audience: Audience): String {
    val friends = audience.friends?.let { if (it == 1) "your 1 friend" else "your $it friends" } ?: "your friends"
    return when (option) {
        Visibility.Everyone -> "Any student free at the same time"
        Visibility.Career -> "${audience.career ?: "Students of your career"} + $friends"
        Visibility.Friends -> friends.replaceFirstChar { it.uppercase() }
    }
}

private fun clockText(moment: LocalDateTime): String = lastUpdatedText(moment).removePrefix("Last updated ")

private fun iconOf(option: Visibility): ImageVector = when (option) {
    Visibility.Everyone -> Icons.Rounded.Public
    Visibility.Career -> Icons.Rounded.School
    Visibility.Friends -> Icons.Rounded.Groups
}

@Composable
private fun OptionCard(option: Visibility, selected: Boolean, preview: String, enabled: Boolean, onTap: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .background(Palette.White, shape)
            .border(if (selected) 2.dp else 1.5.dp, if (selected) Palette.Sky else Palette.Ink.fade(0.12f), shape)
            .inkTap(shape, enabled = enabled, onTap = onTap)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .background((if (selected) Palette.Sky else Palette.Ink).fade(0.1f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(iconOf(option), contentDescription = null, tint = if (selected) Palette.Sky else Palette.Ink.fade(0.55f), modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(option.title, style = Typo.heading(FontWeight.Bold).copy(fontSize = 15.sp, color = Palette.Ink))
            Spacer(Modifier.height(2.dp))
            Text(option.detail, style = Typo.paragraph().copy(fontSize = 12.sp, color = Palette.Ink.fade(0.55f)))
            Spacer(Modifier.height(6.dp))
            Text(preview, style = Typo.label(FontWeight.Bold).copy(fontSize = 12.sp, color = Palette.Teal))
        }
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Box(Modifier.size(12.dp).background(Palette.Sky, CircleShape))
        }
    }
}
