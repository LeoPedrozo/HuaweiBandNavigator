package com.navbridge.app

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class IconStyle(
    val id: String,
    val label: String,
    val preview: String,
    val left: String,
    val right: String,
    val straight: String,
    val slightLeft: String,
    val slightRight: String,
    val roundabout: String,
    val uTurn: String,
    val destination: String
) {
    UNICODE(
        id = "unicode",
        label = "Flechas Unicode",
        preview = "← → ↑ ↖ ↗ ◎ ↓ ★",
        left = "←",
        right = "→",
        straight = "↑",
        slightLeft = "↖",
        slightRight = "↗",
        roundabout = "◎",
        uTurn = "↓",
        destination = "★"
    ),
    ASCII(
        id = "ascii",
        label = "ASCII compatible",
        preview = "[<-] [->] [^] [<^] [^>] [O] [U] [FIN]",
        left = "[<-]",
        right = "[->]",
        straight = "[^]",
        slightLeft = "[<^]",
        slightRight = "[^>]",
        roundabout = "[O]",
        uTurn = "[U]",
        destination = "[FIN]"
    );

    val allIconsPreview: String
        get() = "$left $right $straight $slightLeft $slightRight $roundabout $uTurn $destination"

    companion object {
        fun fromId(id: String?): IconStyle {
            return entries.firstOrNull { it.id == id } ?: UNICODE
        }
    }
}

enum class TestManeuver(val label: String) {
    RIGHT("Derecha"),
    LEFT("Izquierda"),
    STRAIGHT("Recto"),
    SLIGHT_LEFT("Lig. izq."),
    SLIGHT_RIGHT("Lig. der."),
    ROUNDABOUT("Rotonda"),
    U_TURN("Retorno"),
    DESTINATION("Destino");

    fun icon(style: IconStyle): String = when (this) {
        RIGHT -> style.right
        LEFT -> style.left
        STRAIGHT -> style.straight
        SLIGHT_LEFT -> style.slightLeft
        SLIGHT_RIGHT -> style.slightRight
        ROUNDABOUT -> style.roundabout
        U_TURN -> style.uTurn
        DESTINATION -> style.destination
    }

    fun buildTitleAndBody(style: IconStyle): Pair<String, String> {
        val sym = icon(style)
        return when (this) {
            RIGHT -> "$sym 100 m • Gira a la derecha hacia Av. Central" to "$sym 100 m • Hacia Av. Central • Luego: ${style.left}"
            LEFT -> "$sym 50 m • Gira a la izquierda hacia Calle 9" to "$sym 50 m • Hacia Calle 9"
            STRAIGHT -> "$sym 200 m • Continúa recto por Ruta 2" to "$sym 200 m • Por Ruta 2"
            SLIGHT_LEFT -> "$sym 100 m • Mantente a la izquierda hacia Av. Sur" to "$sym 100 m • Hacia Av. Sur"
            SLIGHT_RIGHT -> "$sym 100 m • Mantente a la derecha hacia Av. Norte" to "$sym 100 m • Hacia Av. Norte"
            ROUNDABOUT -> "$sym 100 m • En la rotonda hacia 2.ª salida" to "$sym 100 m • Hacia 2.ª salida"
            U_TURN -> "$sym 50 m • Haz un cambio de sentido" to "$sym 50 m • Cambio de sentido"
            DESTINATION -> "$sym • Llegaste a tu destino" to "$sym • Llegaste a destino"
        }
    }
}

class NavBridgeListener : NotificationListenerService() {

    private var lastManeuverKey: String? = null
    private var lastDistanceThreshold: String? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels(applicationContext)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        activeInstance = this
        if (!isBridgeEnabled(applicationContext)) {
            try {
                requestUnbind()
            } catch (_: Exception) {
            }
        }
    }

    override fun onListenerDisconnected() {
        if (activeInstance === this) {
            activeInstance = null
        }
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (!isBridgeEnabled(applicationContext)) return
        if (sbn == null || sbn.packageName != MAPS_PACKAGE_NAME) return

        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if (!sbn.isOngoing) return

        val extracted = extractNotificationContent(sbn, notification) ?: return
        val cleanTitle = stripArrivalTime(extracted.title)
        val cleanText = stripArrivalTime(extracted.text)
        val cleanSubText = stripArrivalTime(extracted.subText)
        val cleanThen = stripArrivalTime(extracted.thenText)

        val rawSummary = listOf(cleanTitle, cleanText, cleanSubText, cleanThen)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" • ")

        if (rawSummary.isBlank()) return

        _lastIntercepted.value = rawSummary

        if (!shouldEmit(cleanTitle, cleanText, cleanSubText, cleanThen)) {
            return
        }

        val iconStyle = getIconStyle(applicationContext)
        val (formattedTitle, bodyText) = buildNotificationTitleAndBody(
            cleanTitle = cleanTitle,
            cleanText = cleanText,
            cleanSubText = cleanSubText,
            cleanThen = cleanThen,
            combinedText = rawSummary,
            iconStyle = iconStyle
        )

        emitNavigationNotification(
            context = applicationContext,
            title = formattedTitle,
            body = bodyText
        )
    }

    private fun extractNotificationContent(
        sbn: StatusBarNotification,
        notification: Notification
    ): ExtractedContent? {
        val extras = notification.extras
        var title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        var text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        var subText = extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
        val bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val infoText = extras?.getCharSequence(Notification.EXTRA_INFO_TEXT)?.toString()?.trim().orEmpty()
        @Suppress("DEPRECATION")
        val textLines = extras?.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotBlank() } }
            .orEmpty()

        val remoteTexts = extractFromRemoteViews(sbn, notification)

        if (title.isBlank() && text.isBlank()) {
            if (remoteTexts.isEmpty()) return null
            title = remoteTexts.getOrElse(0) { "" }
            text = remoteTexts.getOrElse(1) { "" }
            subText = remoteTexts.drop(2).joinToString(" • ")
        }

        val allCandidates = (listOf(subText, bigText, infoText) + textLines + remoteTexts)
            .flatMap { it.split("\n", "•", "·") }
            .map { it.trim() }
            .filter { it.isNotBlank() }

        val thenText = allCandidates.firstOrNull { THEN_CLAUSE_REGEX.containsMatchIn(it) }.orEmpty()

        return ExtractedContent(
            title = title,
            text = text,
            subText = subText,
            thenText = thenText
        )
    }

    private fun extractFromRemoteViews(
        sbn: StatusBarNotification,
        notification: Notification
    ): List<String> {
        val remoteViews: RemoteViews = notification.bigContentView ?: notification.contentView ?: return emptyList()
        return try {
            val packageContext = createPackageContext(sbn.packageName, Context.CONTEXT_IGNORE_SECURITY)
            val container = FrameLayout(packageContext)
            val rootView = remoteViews.apply(packageContext, container)
            val collected = mutableListOf<String>()
            collectTextViews(rootView, collected)
            collected
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun collectTextViews(view: View, out: MutableList<String>) {
        if (view is TextView) {
            val value = view.text?.toString()?.trim()
            if (!value.isNullOrBlank()) {
                out.add(value)
            }
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                collectTextViews(view.getChildAt(i), out)
            }
        }
    }

    private fun shouldEmit(title: String, text: String, subText: String, thenText: String): Boolean {
        val combined = "$title $text $subText $thenText".trim()
        val maneuverKey = normalizeManeuverKey(combined)
        val currentThreshold = detectDistanceThreshold(combined)

        if (maneuverKey != lastManeuverKey) {
            lastManeuverKey = maneuverKey
            lastDistanceThreshold = currentThreshold
            return true
        }

        if (currentThreshold != null &&
            currentThreshold != THRESHOLD_FAR &&
            currentThreshold != lastDistanceThreshold
        ) {
            lastDistanceThreshold = currentThreshold
            return true
        }

        return false
    }

    private fun normalizeManeuverKey(input: String): String {
        return input
            .lowercase(Locale.ROOT)
            .replace(DISTANCE_TOKEN_REGEX, " ")
            .replace(NOW_TOKEN_REGEX, " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    private fun detectDistanceThreshold(input: String): String? {
        val lower = input.lowercase(Locale.ROOT)
        if (NOW_TOKEN_REGEX.containsMatchIn(lower)) {
            return THRESHOLD_NOW
        }

        val meterMatch = METER_DISTANCE_REGEX.find(lower) ?: return null
        val meters = meterMatch.groupValues[1].toIntOrNull() ?: return null
        return when {
            meters <= 50 -> THRESHOLD_50M
            meters <= 100 -> THRESHOLD_100M
            meters <= 200 -> THRESHOLD_200M
            else -> THRESHOLD_FAR
        }
    }

    private fun buildNotificationTitleAndBody(
        cleanTitle: String,
        cleanText: String,
        cleanSubText: String,
        cleanThen: String,
        combinedText: String,
        iconStyle: IconStyle
    ): Pair<String, String> {
        val indicator = detectTurnIndicator(combinedText, iconStyle)

        // Detecta si la instrucción combina maniobra y destino (ej. "Gira a la derecha hacia Av. Central")
        val primaryInstruction = when {
            cleanText.isNotBlank() && isPureDistance(cleanTitle) -> cleanText
            cleanTitle.isNotBlank() -> cleanTitle
            else -> cleanText
        }

        val splitMatch = DIRECTION_SPLIT_REGEX.find(primaryInstruction)
        val maneuverPart: String
        val towardPart: String

        if (splitMatch != null) {
            val splitIndex = splitMatch.range.first
            maneuverPart = primaryInstruction.substring(0, splitIndex).trim()
            towardPart = primaryInstruction.substring(splitIndex).trim()
                .replaceFirstChar { it.uppercaseChar() }
        } else {
            maneuverPart = if (isPureDistance(cleanTitle) && cleanText.isNotBlank()) cleanText else cleanTitle.ifBlank { cleanText }
            towardPart = when {
                isPureDistance(cleanTitle) && cleanSubText.isNotBlank() -> cleanSubText
                cleanText.isNotBlank() && cleanText != maneuverPart -> cleanText
                cleanSubText.isNotBlank() -> cleanSubText
                else -> maneuverPart
            }
        }

        val distanceToken = if (isPureDistance(cleanTitle)) {
            cleanTitle.trim()
        } else {
            DISTANCE_TOKEN_REGEX.find(combinedText)?.value?.trim().orEmpty()
        }

        val titleWithManeuver = if (distanceToken.isNotBlank() && !maneuverPart.startsWith(distanceToken)) {
            "$distanceToken • $maneuverPart"
        } else {
            maneuverPart
        }.trim()

        val formattedTitle = if (indicator != null && !titleWithManeuver.startsWith(indicator)) {
            "$indicator $titleWithManeuver"
        } else {
            titleWithManeuver
        }

        val fixedPrefix = listOfNotNull(indicator, distanceToken.takeIf { it.isNotBlank() })
            .joinToString(" ")

        val bodyParts = mutableListOf<String>()
        if (fixedPrefix.isNotBlank()) bodyParts.add(fixedPrefix)
        if (towardPart.isNotBlank() && towardPart != maneuverPart) bodyParts.add(towardPart)
        if (cleanSubText.isNotBlank() && !towardPart.contains(cleanSubText) && cleanSubText != cleanThen) {
            bodyParts.add(cleanSubText)
        }
        val formattedThen = formatThenClause(cleanThen, iconStyle)
        if (formattedThen.isNotBlank()) {
            bodyParts.add(formattedThen)
        }
        val bodyText = bodyParts.joinToString(" • ").ifBlank { formattedTitle }

        return formattedTitle to bodyText
    }

    private fun formatThenClause(cleanThen: String, style: IconStyle): String {
        if (cleanThen.isBlank()) return ""
        val detail = cleanThen.replace(THEN_PREFIX_REGEX, "").trim()
        val thenIcon = detectTurnIndicator(detail.ifBlank { cleanThen }, style)
        return when {
            thenIcon != null && detail.isNotBlank() -> "Luego: $thenIcon $detail"
            thenIcon != null -> "Luego: $thenIcon"
            detail.isNotBlank() -> "Luego: $detail"
            else -> ""
        }
    }

    private fun isPureDistance(value: String): Boolean {
        if (value.isBlank()) return false
        return PURE_DISTANCE_REGEX.matches(value.trim())
    }

    private fun detectTurnIndicator(text: String, style: IconStyle): String? {
        val lower = text.lowercase(Locale.ROOT)
        return when {
            containsAny(lower, "rotonda", "roundabout", "glorieta") -> style.roundabout
            containsAny(lower, "retorno", "u-turn", "uturn", "cambio de sentido") -> style.uTurn
            containsAny(lower, "destino", "arrived", "llegado", "destination") -> style.destination
            containsAny(
                lower,
                "ligeramente a la izquierda",
                "slight left",
                "bear left",
                "keep left",
                "mantente a la izquierda"
            ) -> style.slightLeft
            containsAny(
                lower,
                "ligeramente a la derecha",
                "slight right",
                "bear right",
                "keep right",
                "mantente a la derecha"
            ) -> style.slightRight
            containsAny(lower, "izquierda", "left") -> style.left
            containsAny(lower, "derecha", "right") -> style.right
            containsAny(lower, "recto", "straight", "continúa", "continua", "continue", "sigue", "head") -> style.straight
            else -> null
        }
    }

    private fun containsAny(haystack: String, vararg needles: String): Boolean {
        return needles.any { haystack.contains(it) }
    }

    private data class ExtractedContent(
        val title: String,
        val text: String,
        val subText: String,
        val thenText: String
    )

    companion object {
        private const val MAPS_PACKAGE_NAME = "com.google.android.apps.maps"

        private const val CHANNEL_HIGH_ID = "nav_alerts_high"
        private const val CHANNEL_SILENT_ID = "nav_alerts_silent"

        private const val PREFS_NAME = "navbridge_prefs"
        private const val KEY_SILENT_MODE = "silent_mode"
        private const val KEY_ICON_STYLE = "icon_style"
        private const val KEY_BRIDGE_ENABLED = "bridge_enabled"

        private const val NOTIF_ID_A = 1001
        private const val NOTIF_ID_B = 1002

        private const val THRESHOLD_200M = "200 m"
        private const val THRESHOLD_100M = "100 m"
        private const val THRESHOLD_50M = "50 m"
        private const val THRESHOLD_NOW = "NOW"
        private const val THRESHOLD_FAR = "FAR"

        private val DISTANCE_TOKEN_REGEX = Regex("""\b\d+(?:[.,]\d+)?\s*(?:m|km|ft|mi|yd)\b""")
        private val PURE_DISTANCE_REGEX = Regex("""^\d+(?:[.,]\d+)?\s*(?:m|km|ft|mi|yd)$""", RegexOption.IGNORE_CASE)
        private val NOW_TOKEN_REGEX = Regex("""\b(?:ahora|now)\b""")
        private val METER_DISTANCE_REGEX = Regex("""\b(\d+)\s*m\b""")
        private val WHITESPACE_REGEX = Regex("""\s+""")
        private val DIRECTION_SPLIT_REGEX = Regex(
            """\s+(?:hacia|por|en dirección a|en direccion a|toward|towards|onto)\s+""",
            RegexOption.IGNORE_CASE
        )
        private val THEN_CLAUSE_REGEX = Regex(
            """\b(?:luego|despu[eé]s|then|next)\b""",
            RegexOption.IGNORE_CASE
        )
        private val THEN_PREFIX_REGEX = Regex(
            """^\s*(?:luego|despu[eé]s|then|next)\b[:\s-]*""",
            RegexOption.IGNORE_CASE
        )
        private val ETA_SEGMENT_REGEX = Regex(
            """(?:llegada|llega(?:\s+a\s+las)?|arrival|arrives?|eta)\b.*|^\s*\d{1,2}:\d{2}(?:\s*[ap]\.?\s*m\.?)?\s*$""",
            RegexOption.IGNORE_CASE
        )

        private val _lastIntercepted = MutableStateFlow("Sin intercepciones aún")
        val lastIntercepted: StateFlow<String> = _lastIntercepted.asStateFlow()

        private val _lastSent = MutableStateFlow("Sin envíos aún")
        val lastSent: StateFlow<String> = _lastSent.asStateFlow()

        private var activeNotificationId = NOTIF_ID_B
        private val emitLock = Any()
        @Volatile
        private var activeInstance: NavBridgeListener? = null

        internal fun stripArrivalTime(input: String): String {
            if (input.isBlank()) return ""
            return input
                .split("•", "·")
                .map { it.trim() }
                .filter { segment ->
                    segment.isNotBlank() && !ETA_SEGMENT_REGEX.containsMatchIn(segment)
                }
                .joinToString(" • ")
                .trim()
        }

        fun isBridgeEnabled(context: Context): Boolean {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_BRIDGE_ENABLED, true)
        }

        fun setBridgeEnabled(context: Context, enabled: Boolean) {
            val appContext = context.applicationContext
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_BRIDGE_ENABLED, enabled)
                .apply()

            if (enabled) {
                try {
                    requestRebind(ComponentName(appContext, NavBridgeListener::class.java))
                } catch (_: Exception) {
                }
            } else {
                val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                manager.cancel(NOTIF_ID_A)
                manager.cancel(NOTIF_ID_B)
                try {
                    activeInstance?.requestUnbind()
                } catch (_: Exception) {
                }
            }
        }

        fun stopAndExit(activity: Activity) {
            setBridgeEnabled(activity, false)
            activity.finishAndRemoveTask()
            Process.killProcess(Process.myPid())
        }

        fun isSilentMode(context: Context): Boolean {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_SILENT_MODE, false)
        }

        fun setSilentMode(context: Context, enabled: Boolean) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_SILENT_MODE, enabled)
                .apply()
            ensureChannels(context.applicationContext)
        }

        fun getIconStyle(context: Context): IconStyle {
            val saved = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_ICON_STYLE, IconStyle.UNICODE.id)
            return IconStyle.fromId(saved)
        }

        fun setIconStyle(context: Context, style: IconStyle) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_ICON_STYLE, style.id)
                .apply()
        }

        fun sendTestNotification(
            context: Context,
            maneuver: TestManeuver = TestManeuver.RIGHT,
            style: IconStyle = getIconStyle(context)
        ) {
            val appContext = context.applicationContext
            ensureChannels(appContext)
            val (title, body) = maneuver.buildTitleAndBody(style)
            emitNavigationNotification(
                context = appContext,
                title = title,
                body = body
            )
        }

        private fun ensureChannels(context: Context) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val highChannel = NotificationChannel(
                CHANNEL_HIGH_ID,
                "Alertas de navegación (Normal)",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notificaciones de navegación con sonido y visibilidad normal"
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }

            val silentChannel = NotificationChannel(
                CHANNEL_SILENT_ID,
                "Alertas de navegación (Silencioso en teléfono)",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Silencioso en el teléfono, reenviado al reloj"
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(null, null)
                enableVibration(false)
            }

            manager.createNotificationChannel(highChannel)
            manager.createNotificationChannel(silentChannel)
        }

        private fun emitNavigationNotification(context: Context, title: String, body: String) {
            synchronized(emitLock) {
                ensureChannels(context)
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val silent = isSilentMode(context)

                val channelId = if (silent) CHANNEL_SILENT_ID else CHANNEL_HIGH_ID
                val priority = if (silent) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH

                val oldId = activeNotificationId
                val newId = if (oldId == NOTIF_ID_A) NOTIF_ID_B else NOTIF_ID_A
                activeNotificationId = newId

                manager.cancel(oldId)

                val safeBody = body.ifBlank { title }
                val builder = NotificationCompat.Builder(context, channelId)
                    .setSmallIcon(R.drawable.ic_nav_bridge)
                    .setContentTitle(title)
                    .setContentText(safeBody)
                    .setOngoing(false)
                    .setAutoCancel(true)
                    .setOnlyAlertOnce(false)
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                    .setPriority(priority)

                manager.notify(newId, builder.build())

                _lastSent.value = "$title • $safeBody"
            }
        }
    }
}
