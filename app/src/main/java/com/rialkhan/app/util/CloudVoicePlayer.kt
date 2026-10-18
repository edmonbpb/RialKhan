package com.rialkhan.app.util

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Why the cloud voice lane handed over nothing to play, in the vocabulary the *caller* chooses.
 *
 * The network lane (data/network/GeminiSpeechClient.kt, another lane's file) decides these; this enum
 * exists so `util` can report the reason without importing that file. One case per thing the caller can
 * come back with, and the reason is never folded into a generic "failed" — contract 2026-10-18 §3
 * forbids a silent substitution of another voice for any of them.
 */
enum class CloudVoiceFailure { NoApiKey, SanctionBlocked, NoConnection, Rejected, NoAudio }

/**
 * What the cloud lane handed the reading: the bytes it fetched, or the reason it has none.
 *
 * The bytes arrive from the caller. [CloudVoicePlayer] never asks the network for anything, which is
 * what keeps this file free of `data/network` and keeps a refused request from looking like a played
 * one.
 */
sealed class CloudVoiceAudio {

    /** PCM/WAV bytes as the voice service sent them. */
    class Ready(val wav: ByteArray) : CloudVoiceAudio()

    /** Nothing to play, and [failure] is the only thing the app is allowed to claim about why. */
    data class Refused(val failure: CloudVoiceFailure) : CloudVoiceAudio()
}

/**
 * What one reading request ended as, in the words [ChimeOutcome] uses for one cue: the weakest claim
 * the code can honestly make, one name per exit.
 *
 * The press of «بلندخوانی مبلغ» that produced no speech and no reason (the 2026-10-18 cloud voice
 * contract, `docs/reports/raw/cloud-voice-reading-contract-2026-10-18.md`) is what this set exists for:
 * `SpeechHelper.speak` used to return before touching an engine the handset had not given a Persian
 * voice, and the scan card said nothing about it. Every one of the exits below is therefore named, and
 * every named exit except the four quiet ones owes the card a sentence — see [voiceReadingMessageFa].
 */
sealed class VoiceReadingOutcome {

    /** Nothing has been asked of the reading path since the process started. */
    object NotAttempted : VoiceReadingOutcome()

    /** The user stopped the reading. Nothing failed, so nothing is reported as failed. */
    object Stopped : VoiceReadingOutcome()

    /** The cloud audio was handed to the platform player and started. Whether ears heard it is not this class's claim (B-11). */
    object Played : VoiceReadingOutcome()

    /** No cloud voice is wired into [SpeechHelper] and the phone's own engine accepted the text. */
    object DeviceAccepted : VoiceReadingOutcome()

    /** No cloud voice is wired and the phone's own engine would not speak: the state T-22 already words. */
    data class DeviceRefused(val availability: SpeechHelper.VoiceAvailability) : VoiceReadingOutcome()

    /** The cloud lane named a reason for having no audio at all. */
    data class Blocked(val failure: CloudVoiceFailure) : VoiceReadingOutcome()

    /** Something was handed over, but it holds no samples, so there was nothing to write or play. */
    object EmptyAudio : VoiceReadingOutcome()

    /** The playback path threw, or the platform player reported an error code. Only the label travels. */
    data class Failed(val label: String) : VoiceReadingOutcome()

    internal companion object {
        /** Same discipline as [ChimeOutcome.failedWith]: the class name, never a path, a payload or a message. */
        fun failedWith(throwable: Throwable): Failed =
            Failed(throwable.javaClass.simpleName.ifBlank { throwable.javaClass.name })
    }
}

/**
 * The one rule that turns what a reading attempt measured into what the card says. Pure for the same
 * reason [chimeOutcomeOf] is: it is the only place these exits get names.
 *
 * The order is the order the attempt reaches them — a throw outranks the platform error code it may
 * have been carrying, which outranks a reason the caller supplied, which outranks an empty payload —
 * and [VoiceReadingOutcome.Played] is what remains when none of them fired.
 */
internal fun voiceReadingOutcomeOf(
    payloadBytes: Int = 0,
    failure: CloudVoiceFailure? = null,
    playerError: String? = null,
    throwable: Throwable? = null,
): VoiceReadingOutcome = when {
    throwable != null -> VoiceReadingOutcome.failedWith(throwable)
    playerError != null -> VoiceReadingOutcome.Failed(playerError)
    failure != null -> VoiceReadingOutcome.Blocked(failure)
    payloadBytes <= 0 -> VoiceReadingOutcome.EmptyAudio
    else -> VoiceReadingOutcome.Played
}

/** The four things the one cloud-voice slot can reach. */
internal enum class CloudVoiceStage { Started, Finished, Failed, Stopped }

/**
 * Is-speaking after that stage. Only [CloudVoiceStage.Started] leaves a reading in progress; every
 * other stage is an end, including the ones that ended badly — a slot that is still `true` after its
 * player died is how a screen comes to show a reading that stopped minutes ago.
 */
internal fun cloudVoiceIsSpeakingAt(stage: CloudVoiceStage): Boolean = stage == CloudVoiceStage.Started

/**
 * Whether the cached WAV stays on disk after that stage. It stays *only* while it is being read from;
 * a finished, a failed and a stopped playback all delete it. This is the delete-on-failure rule the
 * contract asks for: the bytes stay in the caller's memory cache and can be re-fetched, so a file the
 * app cannot play has no business sitting in `cacheDir`.
 */
internal fun cloudVoiceDeletesFileAt(stage: CloudVoiceStage): Boolean = stage != CloudVoiceStage.Started

/** The subdirectory of `cacheDir` the takes are written to. */
internal const val CloudVoiceCacheDirName = "voice"

internal const val CloudVoiceFilePrefix = "cloud-"
internal const val CloudVoiceFileSuffix = ".wav"

/** Hex characters of the payload digest kept in the file name; 16 of them is 64 bits of fingerprint. */
private const val FingerprintHexLength = 16

/**
 * The file name a payload gets: `cloud-<bytes>-<digest>.wav`.
 *
 * The name is a function of the bytes alone, so the same take written twice lands on one file and a
 * re-read never races a stale copy. The length rides in front of the digest as a second guard: two
 * payloads can only share a name if they share both their length and 64 bits of SHA-256.
 */
internal fun cloudVoiceFileNameOf(wav: ByteArray): String =
    CloudVoiceFilePrefix + wav.size + "-" + sha256Hex(wav).take(FingerprintHexLength) + CloudVoiceFileSuffix

private fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

private fun ByteArray.toHex(): String = buildString(size * 2) {
    // Qualified on purpose: an unqualified `forEach` here binds to the empty StringBuilder that is
    // this lambda's receiver, not to the bytes, and the digest comes back as an empty string — which
    // made every payload of one length share one cache file name.
    this@toHex.forEach { byte ->
        append(Character.forDigit((byte.toInt() shr 4) and 0x0f, HexRadix))
        append(Character.forDigit(byte.toInt() and 0x0f, HexRadix))
    }
}

private const val HexRadix = 16

/**
 * The label the platform's own error code leaves on the outcome. A number the handset reported, in the
 * name the platform gives it — never a file path, never a payload, never a message from the player.
 */
internal fun cloudVoicePlayerErrorLabel(what: Int): String = "MEDIA_ERROR_" + what

/**
 * The tail every refusal owes the user: the reading did not happen. Both words are this repo's
 * own, sliced from the button's own label («بلندخوانی مبلغ», `ui/components/GlassComponents.kt`) and
 * from the "did not happen" clause `ui/viewmodel/MainViewModel.kt` already prints; no new Persian
 * vocabulary enters the app for a fact the app already says. [CloudVoicePlayerTest] re-checks both
 * halves against the files that own them, so a reword there goes red here.
 */
internal const val CloudReadingLabelFa = "\u0628\u0644\u0646\u062f\u062e\u0648\u0627\u0646\u06cc \u0645\u0628\u0644\u063a"
internal const val CloudNotDoneClauseFa = "\u0627\u0646\u062c\u0627\u0645 \u0646\u0634\u062f"

/** «بلندخوانی مبلغ انجام نشد.» — the consequence, stated as a consequence. */
internal const val CloudReadingNotDoneFa = CloudReadingLabelFa + " " + CloudNotDoneClauseFa + "."

/** The Arabic semicolon the repo's own sentences separate their two halves with (U+061B). */
private const val ClauseSeparatorFa = "\u061b"

/** «کلید API جِمینا ذخیره نشده است» — first half of the sentence `ReceiptVisionScanner` owns for NoApiKey. */
internal const val CloudNoKeyClauseFa = "\u06a9\u0644\u06cc\u062f API \u062c\u0650\u0645\u06cc\u0646\u0627 \u0630\u062e\u06cc\u0631\u0647 \u0646\u0634\u062f\u0647 \u0627\u0633\u062a"

/** «اینترنت یا مسیر اتصال به گوگل در دسترس نیست» — first half of the same file's NoConnectivity sentence. */
internal const val CloudNoRouteClauseFa = "\u0627\u06cc\u0646\u062a\u0631\u0646\u062a \u06cc\u0627 \u0645\u0633\u06cc\u0631 \u0627\u062a\u0635\u0627\u0644 \u0628\u0647 \u06af\u0648\u06af\u0644 \u062f\u0631 \u062f\u0633\u062a\u0631\u0633 \u0646\u06cc\u0633\u062a"

/** «گوگل موقعیت جغرافیایی این اتصال را مسدود کرد (تحریم)» — the sanction half of the same map. */
internal const val CloudSanctionClauseFa = "\u06af\u0648\u06af\u0644 \u0645\u0648\u0642\u0639\u06cc\u062a \u062c\u063a\u0631\u0627\u0641\u06cc\u0627\u06cc\u06cc \u0627\u06cc\u0646 \u0627\u062a\u0635\u0627\u0644 \u0631\u0627 \u0645\u0633\u062f\u0648\u062f \u06a9\u0631\u062f (\u062a\u062d\u0631\u06cc\u0645)"

/** The refusal, without the vision lane's words about it. */
internal const val CloudRejectedClauseFa = "\u06af\u0648\u06af\u0644 \u062f\u0631\u062e\u0648\u0627\u0633\u062a \u0631\u0627 \u0631\u062f \u06a9\u0631\u062f"

/** The one new arrangement in this file: Google answered, and the answer carried nothing to play. */
internal const val CloudNoAudioClauseFa = "\u06af\u0648\u06af\u0644 \u067e\u0627\u0633\u062e \u062f\u0627\u062f \u0648\u0644\u06cc \u0686\u06cc\u0632\u06cc \u0628\u0631\u0627\u06cc \u067e\u062e\u0634 \u0646\u0641\u0631\u0633\u062a\u0627\u062f"

/** «چیزی برای پخش ساخته نشد» — the empty-payload clause, taken from `ChimePlayer`'s own EmptyCue line. */
internal const val CloudNothingToPlayClauseFa = "\u0686\u06cc\u0632\u06cc \u0628\u0631\u0627\u06cc \u067e\u062e\u0634 \u0633\u0627\u062e\u062a\u0647 \u0646\u0634\u062f"

/** «مسیر پخش خطا داد» — the errored-path clause, taken from `ChimePlayer`'s own Failed line. */
internal const val CloudPlaybackErrorClauseFa = "\u0645\u0633\u06cc\u0631 \u067e\u062e\u0634 \u062e\u0637\u0627 \u062f\u0627\u062f"

/**
 * The reason the cloud lane handed back, in one line. A blank string is never returned: a refusal that
 * reaches the card with no words is the silent no-op this file was written for.
 */
internal fun cloudVoiceFailureMessageFa(failure: CloudVoiceFailure): String = when (failure) {
    CloudVoiceFailure.NoApiKey -> cloudVoiceNoticeFa(CloudNoKeyClauseFa)
    CloudVoiceFailure.SanctionBlocked -> cloudVoiceNoticeFa(CloudSanctionClauseFa)
    CloudVoiceFailure.NoConnection -> cloudVoiceNoticeFa(CloudNoRouteClauseFa)
    CloudVoiceFailure.Rejected -> cloudVoiceNoticeFa(CloudRejectedClauseFa)
    CloudVoiceFailure.NoAudio -> cloudVoiceNoticeFa(CloudNoAudioClauseFa)
}

private fun cloudVoiceNoticeFa(clauseFa: String): String = "$clauseFa$ClauseSeparatorFa $CloudReadingNotDoneFa"

/**
 * The line the scan card shows under the amount for one reading request. The same shape as
 * [chimeOutcomeMessageFa], for the same reason: `null` is the app admitting it has nothing to report,
 * which is why the card renders nothing instead of guessing.
 *
 * [VoiceReadingOutcome.Played] claims only that the platform player was handed the take and started it
 * — B-11's half, whether a sound reached the speaker, is still a pair of ears and not a return value —
 * and a muted handset therefore shows nothing here as well. That is deliberate: this banner exists to
 * explain a reading that did not happen, never to describe one that did.
 */
internal fun voiceReadingMessageFa(outcome: VoiceReadingOutcome): String? = when (outcome) {
    VoiceReadingOutcome.NotAttempted,
    VoiceReadingOutcome.Stopped,
    VoiceReadingOutcome.Played,
    VoiceReadingOutcome.DeviceAccepted,
    -> null

    is VoiceReadingOutcome.DeviceRefused -> voiceAvailabilityMessage(outcome.availability)
    is VoiceReadingOutcome.Blocked -> cloudVoiceFailureMessageFa(outcome.failure)
    is VoiceReadingOutcome.Failed ->
        "$CloudPlaybackErrorClauseFa (${outcome.label})$ClauseSeparatorFa $CloudReadingNotDoneFa"

    VoiceReadingOutcome.EmptyAudio -> cloudVoiceNoticeFa(CloudNothingToPlayClauseFa)
}

/**
 * PRD.md §4.4 with the 2026-10-18 voice contract — plays back a WAV the cloud lane handed over.
 *
 * The device's own text-to-speech engine is no longer the primary path for the scan card, because on
 * the owner's handset it has no Persian voice and `SpeechHelper.speak` answers that by returning
 * quietly. Here the take is written to `cacheDir/voice/<payload name>.wav`, handed to [MediaPlayer],
 * and deleted the moment it stops being read from — on completion, on a platform error, on a stop and
 * on a release alike. Nothing is left behind and nothing is claimed: [lastOutcome] is what the card
 * renders, and [isSpeaking] is what the player really knows.
 */
class CloudVoicePlayer(context: Context) {

    private val appContext = context.applicationContext

    /** Writes and deletes stay off the thread the player is built on; one thread keeps them ordered. */
    private val fileThread = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "RialKhanCloudVoiceFile").apply { isDaemon = true }
    }

    /** `MediaPlayer` delivers its callbacks on the looper it was created on, so it lives on the main one. */
    private val mainThread = Handler(Looper.getMainLooper())

    private var player: MediaPlayer? = null

    /** The take currently in the cache. Cleared by [discardFile], which is the only way it leaves disk. */
    private var fileInUse: File? = null

    private val _isSpeaking = MutableStateFlow(false)

    /** True only between the platform's `start` and the stage that ended it. */
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _lastOutcome = MutableStateFlow<VoiceReadingOutcome>(VoiceReadingOutcome.NotAttempted)

    /** The outcome the scan card renders; written by [play] and by the reading path that refused to play. */
    val lastOutcome: StateFlow<VoiceReadingOutcome> = _lastOutcome.asStateFlow()

    /**
     * Handed the bytes the caller fetched. A payload with no samples never reaches the disk, and a
     * write or a player that fails reports itself through [lastOutcome] instead of through silence.
     */
    fun play(wav: ByteArray) {
        val accepted = voiceReadingOutcomeOf(payloadBytes = wav.size)
        if (accepted !is VoiceReadingOutcome.Played) {
            _lastOutcome.value = accepted
            return
        }
        // One slot: the newest request owns it, so an older take cannot be the one the user hears.
        stop()
        try {
            fileThread.execute {
                val written = runCatching { writeCacheFile(wav) }
                mainThread.post {
                    if (written.isSuccess) {
                        startPlayback(written.getOrThrow())
                    } else {
                        _lastOutcome.value = voiceReadingOutcomeOf(
                            payloadBytes = wav.size,
                            throwable = written.exceptionOrNull(),
                        )
                    }
                }
            }
        } catch (refused: Throwable) {
            // The write thread had already been let go, so nothing reached the disk and no player was
            // ever built. [ChimePlayer.play] answers the same refusal with a named outcome; so does this.
            _lastOutcome.value = voiceReadingOutcomeOf(payloadBytes = wav.size, throwable = refused)
        }
    }

    /** The reason the cloud lane gave, recorded so the card can say it. Nothing is played and nothing is substituted. */
    internal fun publish(outcome: VoiceReadingOutcome) {
        _lastOutcome.value = outcome
    }

    /** Stops the reading and drops the take. [isSpeaking] goes false on every path, so it cannot go stale. */
    fun stop() {
        mainThread.post { publishStage(CloudVoiceStage.Stopped, VoiceReadingOutcome.Stopped) }
    }

    /** What [com.rialkhan.app.util.SpeechHelper.shutdown] calls: the same stop, then the threads are let go. */
    fun release() {
        mainThread.post {
            publishStage(CloudVoiceStage.Stopped, VoiceReadingOutcome.Stopped)
            fileThread.shutdown()
        }
    }

    private fun writeCacheFile(wav: ByteArray): File {
        val dir = File(appContext.cacheDir, CloudVoiceCacheDirName)
        dir.mkdirs()
        // `mkdirs()` answering false is not checked here on purpose: writing into a directory that is
        // not there throws, and that throw is the exit [play] already names.
        val file = File(dir, cloudVoiceFileNameOf(wav))
        file.writeBytes(wav)
        return file
    }

    /**
     * Builds and starts the player for a take that is already on disk. `prepareAsync` is used rather
     * than `prepare` so a decode never blocks the thread the card is drawn on; the platform's answer —
     * prepared, or an error code — arrives on the listeners below and decides which stage is published.
     */
    private fun startPlayback(file: File) {
        var created: MediaPlayer? = null
        // Claimed before the player is built, not after it: a `setDataSource` that throws is exactly the
        // failure the delete rule exists to clean up, and a file the player never adopted would be
        // nobody's to delete.
        fileInUse = file
        try {
            created = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        // Media usage, so the reading sits at the volume the cue already uses; speech
                        // content, because this is a sentence and not a notification.
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                setDataSource(file.absolutePath)
                setOnPreparedListener { prepared ->
                    // A `stop()` between this callback's queueing and its delivery already released the
                    // player and nulled the field; starting the reading then would be a sound the user
                    // asked to cancel, so the identity is checked and a superseded player is left alone.
                    if (player === prepared) {
                        prepared.start()
                        publishStage(CloudVoiceStage.Started, VoiceReadingOutcome.Played)
                    }
                }
                setOnCompletionListener { publishStage(CloudVoiceStage.Finished, VoiceReadingOutcome.Played) }
                setOnErrorListener { _, what, _ ->
                    publishStage(
                        CloudVoiceStage.Failed,
                        voiceReadingOutcomeOf(playerError = cloudVoicePlayerErrorLabel(what)),
                    )
                    true
                }
            }
            player = created
            created.prepareAsync()
        } catch (thrown: Throwable) {
            runCatching { created?.release() }
            player = null
            // The refused take is deleted by the same rule that deletes one that finished playing.
            publishStage(CloudVoiceStage.Failed, voiceReadingOutcomeOf(throwable = thrown))
        }
    }

    /**
     * The single place a stage of playback is recorded: [isSpeaking] and the cache file both follow the
     * pure rules [cloudVoiceIsSpeakingAt] and [cloudVoiceDeletesFileAt], so the handset's behaviour and
     * the cases [CloudVoicePlayerTest] pins cannot drift apart.
     */
    private fun publishStage(stage: CloudVoiceStage, outcome: VoiceReadingOutcome) {
        _isSpeaking.value = cloudVoiceIsSpeakingAt(stage)
        _lastOutcome.value = outcome
        if (stage != CloudVoiceStage.Started) {
            releasePlayer()
            discardFile()
        }
    }

    private fun releasePlayer() {
        val dying = player ?: return
        player = null
        runCatching { dying.reset() }
        runCatching { dying.release() }
    }

    private fun discardFile() {
        val stale = fileInUse ?: return
        fileInUse = null
        try {
            fileThread.execute { runCatching { stale.delete() } }
        } catch (refused: Throwable) {
            // [release] already let the write thread go, so this delete has to happen here or the take
            // outlives the player that made it. One small file removed on this thread is the cheaper
            // of the two answers; leaving it in `cacheDir` is the other one.
            runCatching { stale.delete() }
        }
    }
}
