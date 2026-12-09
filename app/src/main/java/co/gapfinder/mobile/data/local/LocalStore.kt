package co.gapfinder.mobile.data.local

import android.content.Context
import co.gapfinder.mobile.domain.CampusSpot
import co.gapfinder.mobile.domain.EnergyLevel
import co.gapfinder.mobile.domain.FreeWindow
import co.gapfinder.mobile.domain.Hangout
import co.gapfinder.mobile.domain.HangoutState
import co.gapfinder.mobile.domain.Hobby
import co.gapfinder.mobile.domain.Lecture
import co.gapfinder.mobile.domain.MatchHistoryItem
import co.gapfinder.mobile.domain.MatchRating
import co.gapfinder.mobile.domain.Member
import co.gapfinder.mobile.domain.Pastime
import co.gapfinder.mobile.domain.PairingState
import co.gapfinder.mobile.domain.Weekday
import co.gapfinder.mobile.foundation.mapNodes
import co.gapfinder.mobile.foundation.toJsonArray
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Duration
import java.time.LocalDateTime
import co.gapfinder.mobile.domain.ChatMessage
import co.gapfinder.mobile.domain.ChatStatus

/** Horario guardado en el teléfono. */
data class SavedTimetable(val lectures: List<Lecture>, val windows: List<FreeWindow>)

/** Mis open tables guardadas en el teléfono y el momento en que se bajaron del backend. */
data class SavedHangouts(val hosted: List<Hangout>, val attended: List<Hangout>, val savedAt: LocalDateTime)

/** Mesas abiertas del mapa guardadas en el teléfono, en cuáles participa el usuario y cuándo se bajaron. */
data class SavedBoard(val listings: List<Hangout>, val joinedIds: Set<Int>, val savedAt: LocalDateTime)

/** Una mesa guardada, si el usuario ya está en ella y cuándo se bajó del backend. */
data class SavedHangout(val hangout: Hangout, val joined: Boolean, val savedAt: LocalDateTime)

/** Historial de matches guardado en el teléfono y el momento en que se bajó del backend. */
data class SavedMatchHistory(val items: List<MatchHistoryItem>, val savedAt: LocalDateTime)

/** Catálogo guardado y el momento en que se bajó del backend. */
data class SavedCatalog<T>(val items: List<T>, val savedAt: LocalDateTime)

/**
 * Puerta de entrada al almacenamiento local. Las pantallas guardan y leen modelos del dominio
 * (Lecture, FreeWindow, Hangout) y aquí se traducen a las entidades de Room, igual que
 * los repositorios REST traducen el JSON del backend.
 */
object LocalStore {
    private lateinit var db: GapFinderDatabase

    fun attach(context: Context) {
        if (::db.isInitialized) return
        db = GapFinderDatabase.get(context)
    }

    // ============================================================ Horario

    /** Horario guardado del usuario, o null si nunca se guardó. */
    suspend fun timetableOf(memberId: Int): SavedTimetable? {
        val dao = db.timetable()
        val lectures = dao.lecturesOf(memberId).map { it.toLecture() }
        val windows = dao.windowsOf(memberId).map { it.toWindow() }
        if (lectures.isEmpty() && windows.isEmpty()) return null
        return SavedTimetable(lectures, windows)
    }

    suspend fun saveTimetable(memberId: Int, lectures: List<Lecture>, windows: List<FreeWindow>) {
        val now = LocalDateTime.now()
        db.timetable().replace(
            memberId,
            lectures.map { it.toEntity(memberId, now) },
            windows.map { it.toEntity(memberId, now) },
        )
    }

    // ============================================================ Mis open tables

    private val MINE = listOf(HangoutRole.HOSTED, HangoutRole.ATTENDED)
    private val BOARD = listOf(HangoutRole.BOARD)

    /** Mesas guardadas del usuario, o null si nunca se guardaron. */
    suspend fun myHangoutsOf(memberId: Int): SavedHangouts? {
        val dao = db.myHangouts()
        val savedAt = dao.lastSavedAt(memberId, MINE) ?: return null
        val (hosted, attended) = dao.listOf(memberId, MINE).partition { it.role == HangoutRole.HOSTED }
        return SavedHangouts(hosted.map { it.toHangout() }, attended.map { it.toHangout() }, savedAt)
    }

    suspend fun saveMyHangouts(memberId: Int, hosted: List<Hangout>, attended: List<Hangout>) {
        val now = LocalDateTime.now()
        db.myHangouts().replace(
            memberId,
            MINE,
            hosted.map { it.toEntity(memberId, HangoutRole.HOSTED, now) } +
                attended.map { it.toEntity(memberId, HangoutRole.ATTENDED, now) },
        )
    }

    // ============================================================ Mesas del mapa

    /** Mesas abiertas guardadas del mapa, o null si nunca se guardaron. */
    suspend fun boardOf(memberId: Int): SavedBoard? {
        val dao = db.myHangouts()
        val savedAt = dao.lastSavedAt(memberId, BOARD) ?: return null
        val rows = dao.listOf(memberId, BOARD)
        return SavedBoard(rows.map { it.toHangout() }, rows.filter { it.joined }.map { it.id }.toSet(), savedAt)
    }

    suspend fun saveBoard(memberId: Int, listings: List<Hangout>, joinedIds: Set<Int>) {
        val now = LocalDateTime.now()
        db.myHangouts().replace(
            memberId,
            BOARD,
            listings.map { it.toEntity(memberId, HangoutRole.BOARD, now).copy(joined = it.id in joinedIds) },
        )
    }

    /** Una mesa guardada en el mapa o en mis mesas, para el detalle sin red. */
    suspend fun hangoutById(memberId: Int, id: Int): SavedHangout? =
        db.myHangouts().byId(memberId, id)?.let {
            SavedHangout(it.toHangout(), joined = it.role != HangoutRole.BOARD || it.joined, savedAt = it.savedAt)
        }

    // ============================================================ Mis matches

    /** Historial de matches guardado del usuario, o null si nunca se guardó. */
    suspend fun matchHistoryOf(memberId: Int): SavedMatchHistory? {
        val dao = db.matchHistory()
        val savedAt = dao.lastSavedAt(memberId) ?: return null
        return SavedMatchHistory(dao.listOf(memberId).map { it.toItem() }, savedAt)
    }

    suspend fun saveMatchHistory(memberId: Int, items: List<MatchHistoryItem>) {
        val now = LocalDateTime.now()
        db.matchHistory().replace(memberId, items.map { it.toEntity(memberId, now) })
    }

    /** Calificaciones hechas sin red que siguen en la cola, por id de match. */
    suspend fun pendingRatingsOf(memberId: Int): Map<Int, MatchRating> =
        db.matchHistory().pendingOf(memberId).associate { it.matchId to MatchRating(it.myStars ?: 0, it.myComment, it.myRatedAt) }

    /** Muestra la calificación de inmediato (optimista) y bloquea volver a calificar mientras se envía. */
    suspend fun markRatingPending(memberId: Int, matchId: Int, stars: Int, comment: String?) {
        val dao = db.matchHistory()
        val row = dao.byId(memberId, matchId) ?: return
        dao.put(
            row.copy(
                myStars = stars,
                myComment = comment,
                myRatedAt = LocalDateTime.now(),
                canRate = false,
                ratingPending = true,
            )
        )
    }

    /**
     * La calificación salió de la cola. Si se envió (o el backend dijo que ya existía) queda como está,
     * sin la marca de pendiente; si fue rechazada vuelve a "por calificar".
     */
    suspend fun settleRating(memberId: Int, matchId: Int, accepted: Boolean) {
        val dao = db.matchHistory()
        val row = dao.byId(memberId, matchId) ?: return
        dao.put(
            if (accepted) row.copy(ratingPending = false)
            else row.copy(myStars = null, myComment = null, myRatedAt = null, canRate = true, ratingPending = false)
        )
    }

        // ============================================================ Chat con amigos

    /** Estrategia: local storage. Conversación guardada con ese amigo, en orden (vacía si no hay nada). */
    suspend fun chatWith(memberId: Int, friendId: Int): List<ChatMessage> =
        db.chatMessages().conversation(memberId, friendId).map { it.toMessage() }

    /** Un mensaje guardado, o null si ya no está (por ejemplo, después de cerrar sesión). */
    suspend fun chatMessage(clientId: String): ChatMessage? = db.chatMessages().byClientId(clientId)?.toMessage()

    /** Guarda un mensaje escrito en el teléfono (queda PENDING hasta que el backend lo tenga). */
    suspend fun saveChatMessage(memberId: Int, friendId: Int, message: ChatMessage) =
        db.chatMessages().put(message.toEntity(memberId, friendId))

    /** Guarda en una sola transacción el lote que llegó del backend. */
    suspend fun saveChatPage(memberId: Int, friendId: Int, messages: List<ChatMessage>) =
        db.chatMessages().saveFromServer(messages.map { it.toEntity(memberId, friendId) })

    /** El backend ya lo tiene (201, o 409 porque ya estaba guardado). Devuelve el mensaje actualizado. */
    suspend fun markChatSent(clientId: String): ChatMessage? =
        updateChat(clientId) { it.copy(status = ChatStatus.SENT, failReason = null) }

    /** Vuelve a esperar envío (botón Retry): mismo clientId, así el backend no lo duplica. */
    suspend fun markChatPending(clientId: String): ChatMessage? =
        updateChat(clientId) { it.copy(status = ChatStatus.PENDING, failReason = null) }

    /** El backend lo rechazó. Sin [reason] se conserva el motivo que ya tenía. */
    suspend fun markChatFailed(clientId: String, reason: String?): ChatMessage? =
        updateChat(clientId) {
            it.copy(status = ChatStatus.FAILED, failReason = reason ?: it.failReason ?: "Couldn't send this message")
        }

    private suspend fun updateChat(clientId: String, change: (ChatMessageEntity) -> ChatMessageEntity): ChatMessage? {
        val dao = db.chatMessages()
        val row = dao.byClientId(clientId) ?: return null
        return change(row).also { dao.put(it) }.toMessage()
    }


    // ============================================================ Catálogos

    suspend fun saveHobbies(items: List<Hobby>) = saveCatalog(HOBBIES, items.toJsonArray { it.encode() })

    suspend fun hobbies(): SavedCatalog<Hobby>? = catalog(HOBBIES, Hobby::decode)

    suspend fun savePastimes(items: List<Pastime>) = saveCatalog(PASTIMES, items.toJsonArray { it.encode() })

    suspend fun pastimes(): SavedCatalog<Pastime>? = catalog(PASTIMES, Pastime::decode)

    suspend fun saveSpots(items: List<CampusSpot>) = saveCatalog(SPOTS, items.toJsonArray { it.encode() })

    suspend fun spots(): SavedCatalog<CampusSpot>? = catalog(SPOTS, CampusSpot::decode)

    private const val HOBBIES = "hobbies"
    private const val PASTIMES = "pastimes"
    private const val SPOTS = "spots"

    private suspend fun saveCatalog(name: String, json: JSONArray) =
        db.catalogs().save(CatalogEntity(name, json.toString(), LocalDateTime.now()))

    private suspend fun <T> catalog(name: String, decode: (JSONObject) -> T): SavedCatalog<T>? {
        val row = db.catalogs().of(name) ?: return null
        return SavedCatalog(JSONArray(row.json).mapNodes(decode), row.savedAt)
    }

    // ============================================================ Borrador del wizard

    suspend fun draftOf(memberId: Int): HangoutDraftEntity? = db.hangoutDrafts().of(memberId)

    suspend fun saveDraft(draft: HangoutDraftEntity) = db.hangoutDrafts().save(draft)

    suspend fun discardDraft(memberId: Int) = db.hangoutDrafts().discard(memberId)

    // ============================================================ Acciones pendientes

    /** DAO de la cola de acciones; solo lo usa [co.gapfinder.mobile.data.outbox.Outbox]. */
    internal fun pendingActions(): PendingActionDao = db.pendingActions()

    // ============================================================ Recordatorios de gap

    /** DAO de los recordatorios de gap; lo usan GapReminders, su worker y su reporte (Sprint 3). */
    internal fun gapReminders(): GapReminderDao = db.gapReminders()

    // ============================================================ Sesión

    /** Borra todo lo guardado (logout), incluidas las fotos de borradores sin publicar. */
    suspend fun wipe() = withContext(Dispatchers.IO) {
        db.hangoutDrafts().photoPaths().forEach { File(it).delete() }
        db.clearAllTables()
    }
}

// ============================================================ Traducción dominio ↔ Room

private fun Lecture.toEntity(memberId: Int, savedAt: LocalDateTime) = LectureEntity(
    id = id,
    memberId = memberId,
    subject = subject,
    location = location,
    day = day.wire,
    startsAt = startsAt,
    endsAt = endsAt,
    savedAt = savedAt,
)

private fun LectureEntity.toLecture() = Lecture(
    id = id,
    subject = subject,
    location = location,
    day = Weekday.parse(day),
    startsAt = startsAt,
    endsAt = endsAt,
)

private fun FreeWindow.toEntity(memberId: Int, savedAt: LocalDateTime) = FreeWindowEntity(
    id = id,
    memberId = memberId,
    startsAt = startsAt,
    endsAt = endsAt,
    savedAt = savedAt,
)

private fun FreeWindowEntity.toWindow() = FreeWindow(
    id = id,
    startsAt = startsAt,
    endsAt = endsAt,
    ownerId = memberId,
)

private fun Hangout.toEntity(memberId: Int, role: HangoutRole, savedAt: LocalDateTime) = MyHangoutEntity(
    memberId = memberId,
    id = id,
    role = role,
    title = title,
    description = description,
    startsAt = startsAt,
    endsAt = endsAt,
    maxParticipants = maxParticipants,
    state = state.wire,
    pastimeId = pastime?.id,
    pastimeName = pastime?.name,
    hostId = host?.id,
    hostName = host?.name,
    hostAvatarUrl = host?.avatarUrl,
    spotId = spot?.id,
    spotName = spot?.name,
    photoUrl = photoUrl,
    savedAt = savedAt,
)

private fun MatchHistoryItem.toEntity(memberId: Int, savedAt: LocalDateTime) = MatchHistoryEntity(
    memberId = memberId,
    matchId = matchId,
    status = state.wire,
    startsAt = startsAt,
    endsAt = endsAt,
    score = score,
    otherId = other.id,
    otherName = other.name,
    otherCareer = other.career,
    otherSemester = other.semester,
    otherAvatarUrl = other.avatarUrl,
    myStars = myRating?.stars,
    myComment = myRating?.comment,
    myRatedAt = myRating?.ratedAt,
    theirStars = otherRating?.stars,
    theirComment = otherRating?.comment,
    theirRatedAt = otherRating?.ratedAt,
    canRate = canRate,
    ratingPending = ratingPending,
    savedAt = savedAt,
)

private fun MatchHistoryEntity.toItem() = MatchHistoryItem(
    matchId = matchId,
    state = PairingState.parse(status),
    startsAt = startsAt,
    endsAt = endsAt,
    score = score,
    other = Member(
        id = otherId,
        name = otherName,
        email = "",
        career = otherCareer,
        semester = otherSemester,
        avatarUrl = otherAvatarUrl,
    ),
    myRating = myStars?.let { MatchRating(it, myComment, myRatedAt) },
    otherRating = theirStars?.let { MatchRating(it, theirComment, theirRatedAt) },
    canRate = canRate,
    ratingPending = ratingPending,
)
private fun ChatMessage.toEntity(memberId: Int, friendId: Int) = ChatMessageEntity(
    clientId = clientId,
    serverId = serverId,
    memberId = memberId,
    friendId = friendId,
    senderId = senderId,
    content = content,
    createdAt = createdAt,
    status = status,
    failReason = failReason,
)

private fun ChatMessageEntity.toMessage() = ChatMessage(
    clientId = clientId,
    serverId = serverId,
    senderId = senderId,
    // Si lo mandé yo lo recibe el amigo; si no, lo recibo yo
    receiverId = if (senderId == memberId) friendId else memberId,
    content = content,
    createdAt = createdAt,
    status = status,
    failReason = failReason,
)

/** Arma la mesa con lo guardado; los datos del creador y del edificio que no se guardan quedan vacíos. */
private fun MyHangoutEntity.toHangout() = Hangout(
    id = id,
    title = title,
    description = description,
    startsAt = startsAt,
    endsAt = endsAt,
    maxParticipants = maxParticipants,
    state = HangoutState.parse(state),
    pastime = pastimeId?.let {
        Pastime(
            id = it,
            name = pastimeName ?: title,
            durationMinutes = Duration.between(startsAt, endsAt).toMinutes().toInt(),
            energy = EnergyLevel.parse(null),
        )
    },
    host = hostId?.let { Member(id = it, name = hostName ?: "", email = "", career = "", avatarUrl = hostAvatarUrl) },
    spot = spotId?.let { CampusSpot(id = it, name = spotName ?: "") },
    photoUrl = photoUrl,
)
