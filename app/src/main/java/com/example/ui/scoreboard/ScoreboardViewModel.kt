package com.example.ui.scoreboard

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.SoundPlayer
import com.example.data.model.ActiveGameState
import com.example.data.model.Player
import com.example.data.model.PlayerResult
import com.example.data.model.RoundEntry
import com.example.data.model.ScoringRule
import com.example.data.repository.GameRepository
import com.example.util.HapticUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class ScoreboardUiState(
    val isLoading: Boolean = true,
    val hasActiveGame: Boolean = false,
    val players: List<Player> = emptyList(),
    val rounds: List<RoundEntry> = emptyList(),
    val scoringRule: ScoringRule = ScoringRule.LOWEST_WINS,
    val isGameFinished: Boolean = false,
    val finalResults: List<PlayerResult> = emptyList(),
    val recentPlayerNames: List<String> = emptyList(),
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val isAnnouncing: Boolean = false
) {
    val currentRoundNumber: Int
        get() = rounds.size + 1

    val currentLeaderId: Int?
        get() {
            if (players.isEmpty() || rounds.isEmpty()) return null
            return if (scoringRule == ScoringRule.LOWEST_WINS) {
                players.minByOrNull { it.totalScore }?.id
            } else {
                players.maxByOrNull { it.totalScore }?.id
            }
        }
}

class ScoreboardViewModel(application: Application) : AndroidViewModel(application) {
    val repository = GameRepository(application)
    val soundPlayer = SoundPlayer(application)
    val speechManager = com.example.audio.SpeechManager(application)
    val hapticUtil = HapticUtil(application)

    private val _uiState = MutableStateFlow(ScoreboardUiState())
    val uiState: StateFlow<ScoreboardUiState> = _uiState.asStateFlow()

    private val pendingWrites = kotlinx.coroutines.channels.Channel<suspend () -> Unit>(
        kotlinx.coroutines.channels.Channel.UNLIMITED
    )
    private val nameJobs = mutableMapOf<String, kotlinx.coroutines.Job>()

    /** Speaks the standings: best first, numbers as words. Cached per exact text, so a repeat costs nothing. */
    fun announceStandings() {
        val state = _uiState.value
        if (state.isAnnouncing || state.players.isEmpty()) return
        val text = com.example.audio.StandingsAnnouncement.build(state.players, state.scoringRule, state.rounds.size)
        val service = speechManager.elevenLabsService
        val voice = service.getConfigManager().getSettings()
        val volume = repository.getSettings().masterVolume
        val play = { file: java.io.File ->
            speechManager.recorderHelper.playAudio(file.absolutePath, volume) {
                _uiState.update { it.copy(isAnnouncing = false) }
            }
        }
        _uiState.update { it.copy(isAnnouncing = true) }
        service.getCachedFile(text, voice)?.let { play(it); return }
        viewModelScope.launch {
            // Once the credits are known to be used up, go straight to the phone voice this session.
            var result = if (outOfCredits && repository.getSettings().phoneVoiceFallback)
                Result.failure(Exception("quota")) else service.generateSpeech(text, voice)
            // A busy server or a dropped connection usually works on a second try.
            repeat(2) {
                val error = result.exceptionOrNull()?.message ?: return@repeat
                if (!isWorthRetrying(error)) return@repeat
                kotlinx.coroutines.delay(2000L * (it + 1))
                result = service.generateSpeech(text, voice)
            }
            val file = result.getOrNull()
            if (file != null) { play(file); return@launch }
            val error = result.exceptionOrNull()?.message.orEmpty().lowercase()
            if ("quota" in error || "credits" in error) outOfCredits = true
            val reason = standingsErrorMessage(result.exceptionOrNull()?.message)
            if (!repository.getSettings().phoneVoiceFallback) {
                _uiState.update { it.copy(isAnnouncing = false, errorMessage = reason) }
                return@launch
            }
            com.example.audio.PhoneVoice.speak(getApplication(), text, volume) { spoken ->
                _uiState.update {
                    if (spoken) it.copy(isAnnouncing = false)
                    else it.copy(isAnnouncing = false, errorMessage = "$reason\nوصوت الجوال العربي غير متوفر في هذا الجهاز.")
                }
            }
        }
    }

    private var outOfCredits = false

    private fun isWorthRetrying(error: String): Boolean {
        val e = error.lowercase()
        if ("quota" in e || "رمز 401" in e || "رمز 400" in e || "رمز 402" in e || "المفتاح" in e) return false
        return true
    }

    private fun standingsErrorMessage(error: String?): String {
        val e = error.orEmpty().lowercase()
        return when {
            "quota" in e || "credits" in e || "رمز 402" in e ->
                "تعذّر تجهيز النشرة: خلص رصيد الأصوات في ElevenLabs لهذا الشهر."
            "رمز 401" in e || "المفتاح" in e ->
                "تعذّر تجهيز النشرة: مفتاح ElevenLabs مرفوض."
            "رمز 429" in e || "busy" in e || "concurrent" in e ->
                "تعذّر تجهيز النشرة: خادم الأصوات مشغول، حاول بعد شوي."
            "الشبكة" in e || "timeout" in e ->
                "تعذّر تجهيز النشرة: الاتصال ضعيف، حاول مرة ثانية."
            else -> "تعذّر تجهيز النشرة. حاول مرة ثانية." + (error?.let { "\n($it)" } ?: "")
        }
    }

    fun clearError() { _uiState.update { it.copy(errorMessage = null) } }

    private fun enqueueWrite(block: suspend () -> Unit) {
        pendingWrites.trySend(block)
    }

    fun preparePlayerNames(names: List<String>) {
        val preferences = repository.getSettings()
        if (!preferences.soundEnabled || !preferences.voiceAnnouncePlayer || preferences.muteAll) return
        names.map(String::trim).filter { it.isNotEmpty() && it.length <= 30 }.distinct().forEach { name ->
            if (nameJobs[name]?.isActive == true) return@forEach
            val service = speechManager.elevenLabsService
            val settings = service.getConfigManager().getSettings()
            // The turn call and the victory call are both ready before the game needs them.
            val phrases = listOf(getEffectiveTurnPhrase(name) to settings, victoryPhrase(name) to victoryVoice())
                .filterNot { (text, voice) -> service.isCached(text, voice) }
            if (phrases.isEmpty() || !service.hasValidApiKey()) return@forEach
            nameJobs[name] = viewModelScope.launch {
                phrases.forEach { (text, voice) -> service.generateSpeech(text, voice) }
            }
        }
    }

    init {
        viewModelScope.launch {
            for (write in pendingWrites) {
                try {
                    write()
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    _uiState.update { it.copy(isSaving = false, errorMessage = "تعذّر حفظ اللعبة. حاول مرة أخرى.") }
                }
            }
        }
        loadGameState()
    }

    private fun victoryPhrase(playerName: String): String = "مبرووووك الفوز يا ${playerName.trim()}!"

    /** Excited delivery for the winner's call (the approved samples used these settings). */
    private fun victoryVoice() = speechManager.elevenLabsService.getConfigManager().getSettings()
        .copy(stability = 0.25f, similarityBoost = 0.8f, style = 0.7f)

    private fun getEffectiveTurnPhrase(playerName: String): String {
        val clean = playerName.trim()
        val slots = repository.getCustomSoundSlots(emptyList())
        val turnSlot = slots.find { it.id == "turn_general" }
        val rawTemplate = turnSlot?.customText?.ifBlank { "يلا يا {الاسم}، دورك" } ?: "يلا يا {الاسم}، دورك"
        return rawTemplate.replace("{الاسم}", clean).trim()
    }

    fun loadGameState() {
        viewModelScope.launch {
            val savedState = repository.loadActiveGame()
            val recentNames = repository.getLastPlayerNames()

            if (savedState != null && savedState.players.isNotEmpty()) {
                val recalculatedPlayers = calculatePlayerTotals(savedState.players, savedState.rounds)
                com.example.data.repository.GameSessionManager.setPlayers(recalculatedPlayers, resetTurnToFirst = false)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        hasActiveGame = true,
                        players = recalculatedPlayers,
                        rounds = savedState.rounds,
                        scoringRule = savedState.scoringRule,
                        isGameFinished = savedState.isFinished,
                        recentPlayerNames = recentNames
                    )
                }
                if (savedState.isFinished) {
                    _uiState.update { it.copy(finalResults = computeFinalResults(recalculatedPlayers, savedState.scoringRule)) }
                } else {
                    checkAndRegenerateIfTemplateUpdated(recalculatedPlayers)
                }
            } else {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        hasActiveGame = false,
                        recentPlayerNames = recentNames
                    )
                }
            }
        }
    }

    fun startNewGame(
        playerNames: List<String>,
        playerColors: List<Long>,
        scoringRule: ScoringRule
    ) {
        if (_uiState.value.isSaving || _uiState.value.isLoading) return
        val newPlayers = playerNames.take(6).mapIndexed { idx, name ->
            Player(
                id = idx + 1,
                name = name.trim().take(30).ifBlank { "لاعب ${idx + 1}" },
                colorHex = playerColors.getOrElse(idx) { 0xFF1976D2 },
                totalScore = 0
            )
        }

        repository.saveLastPlayerNames(playerNames)
        com.example.data.repository.GameSessionManager.setPlayers(newPlayers, resetTurnToFirst = true)

        val newState = ActiveGameState(
            players = newPlayers,
            rounds = emptyList(),
            scoringRule = scoringRule,
            isFinished = false
        )

        _uiState.update {
            it.copy(
                hasActiveGame = true,
                players = newPlayers,
                rounds = emptyList(),
                scoringRule = scoringRule,
                isGameFinished = false,
                finalResults = emptyList()
            )
        }

        enqueueWrite {
            repository.saveActiveGame(newState)
        }

        pregenerateVoicesForPlayers(newPlayers)
    }

    private fun pregenerateVoicesForPlayers(players: List<Player>) {
        preparePlayerNames(players.map { it.name })
    }

    private fun checkAndRegenerateIfTemplateUpdated(players: List<Player>) {
        preparePlayerNames(players.map { it.name })
    }

    fun addRound(scores: Map<Int, Int>) {
        if (_uiState.value.isSaving || _uiState.value.isGameFinished) return
        val currentRounds = _uiState.value.rounds.toMutableList()
        val nextRoundNumber = currentRounds.size + 1
        currentRounds.add(RoundEntry(nextRoundNumber, scores))

        val updatedPlayers = calculatePlayerTotals(_uiState.value.players, currentRounds)

        _uiState.update {
            it.copy(
                rounds = currentRounds,
                players = updatedPlayers
            )
        }

        val settings = repository.getSettings()
        hapticUtil.vibrateTick(settings.hapticEnabled)

        persistState(updatedPlayers, currentRounds, _uiState.value.scoringRule, false)
        if (settings.autoAnnounceStandings && settings.soundEnabled && !settings.muteAll) announceStandings()
    }

    fun editRound(roundNumber: Int, updatedScores: Map<Int, Int>) {
        if (_uiState.value.isSaving || _uiState.value.isGameFinished) return
        val currentRounds = _uiState.value.rounds.map { r ->
            if (r.roundNumber == roundNumber) r.copy(scores = updatedScores) else r
        }
        val updatedPlayers = calculatePlayerTotals(_uiState.value.players, currentRounds)

        _uiState.update {
            it.copy(
                rounds = currentRounds,
                players = updatedPlayers
            )
        }
        persistState(updatedPlayers, currentRounds, _uiState.value.scoringRule, false)
    }

    fun deleteRound(roundNumber: Int) {
        if (_uiState.value.isSaving || _uiState.value.isGameFinished) return
        val filtered = _uiState.value.rounds.filter { it.roundNumber != roundNumber }
        // Re-index remaining rounds
        val reindexed = filtered.mapIndexed { index, roundEntry ->
            roundEntry.copy(roundNumber = index + 1)
        }
        val updatedPlayers = calculatePlayerTotals(_uiState.value.players, reindexed)

        _uiState.update {
            it.copy(
                rounds = reindexed,
                players = updatedPlayers
            )
        }
        persistState(updatedPlayers, reindexed, _uiState.value.scoringRule, false)
    }

    fun undoLastRound() {
        if (_uiState.value.isSaving || _uiState.value.isGameFinished) return
        if (_uiState.value.rounds.isNotEmpty()) {
            val updatedRounds = _uiState.value.rounds.dropLast(1)
            val updatedPlayers = calculatePlayerTotals(_uiState.value.players, updatedRounds)
            _uiState.update {
                it.copy(
                    rounds = updatedRounds,
                    players = updatedPlayers
                )
            }
            persistState(updatedPlayers, updatedRounds, _uiState.value.scoringRule, false)
        }
    }

    fun finishGame() {
        val state = _uiState.value
        if (state.players.isEmpty() || state.isGameFinished || state.isSaving) return

        com.example.data.repository.GameSessionManager.stopCurrentTurn()
        val results = computeFinalResults(state.players, state.scoringRule)

        _uiState.update {
            it.copy(
                isSaving = true,
                errorMessage = null
            )
        }

        val winner = results.firstOrNull()
        val winnerName = winner?.name ?: "الفائز"
        val winnerScore = winner?.totalScore ?: 0

        val settings = repository.getSettings()
        hapticUtil.vibrateVictory(settings.hapticEnabled)
        if (settings.soundEnabled && !settings.muteAll) {
            val app = getApplication<Application>()
            val music = com.example.audio.VictoryMusic
            val choice = music.resolve(app, settings.victoryMusic)
            val soleWinner = results.filter { it.isWinner }.singleOrNull()
            val service = speechManager.elevenLabsService
            val named = soleWinner?.let { service.getCachedFile(victoryPhrase(it.name), victoryVoice()) }
            // The winner's call (or the generic "مبروك الفوز" when the name is not ready).
            val sayCongrats: (() -> Unit) -> Unit = { done ->
                if (named != null) speechManager.recorderHelper.playAudio(named.absolutePath, settings.masterVolume) { done() }
                else speechManager.playVictory(repository.getCustomSoundSlots(state.players), settings.masterVolume, false) { done() }
            }
            when (choice) {
                music.NONE -> sayCongrats {}
                music.SHORT_TUNE -> sayCongrats { soundPlayer.playCelebrationFanfare(true, settings.masterVolume, false) }
                else -> if (music.playBeat(app, choice, settings.masterVolume)) {
                    // Drums first, then the call over the beat.
                    viewModelScope.launch { delay(music.VOICE_DELAY_MS); sayCongrats {} }
                } else {
                    sayCongrats { soundPlayer.playCelebrationFanfare(true, settings.masterVolume, false) }
                }
            }
        }

        enqueueWrite {
            repository.saveCompletedGame(
                rule = state.scoringRule,
                roundsCount = state.rounds.size,
                winnerName = winnerName,
                winnerScore = winnerScore,
                results = results
            )
            _uiState.update { it.copy(isSaving = false, isGameFinished = true, finalResults = results) }
        }
    }

    fun startNewGameSamePlayers() {
        if (_uiState.value.isSaving) return
        val currentPlayers = _uiState.value.players.map { it.copy(totalScore = 0) }
        val rule = _uiState.value.scoringRule

        com.example.data.repository.GameSessionManager.setPlayers(currentPlayers, resetTurnToFirst = true)

        _uiState.update {
            it.copy(
                hasActiveGame = true,
                players = currentPlayers,
                rounds = emptyList(),
                isGameFinished = false,
                finalResults = emptyList()
            )
        }
        persistState(currentPlayers, emptyList(), rule, false)
        pregenerateVoicesForPlayers(currentPlayers)
    }

    fun resetToNewGameSetup() {
        if (_uiState.value.isSaving) return
        _uiState.update {
            it.copy(
                hasActiveGame = false,
                isGameFinished = false,
                finalResults = emptyList()
            )
        }
        enqueueWrite {
            repository.clearActiveGame()
        }
    }

    private fun computeFinalResults(players: List<Player>, rule: ScoringRule): List<PlayerResult> {
        val sorted = if (rule == ScoringRule.LOWEST_WINS) {
            players.sortedBy { it.totalScore }
        } else {
            players.sortedByDescending { it.totalScore }
        }

        val bestScore = sorted.firstOrNull()?.totalScore ?: 0

        var currentRank = 1
        return sorted.mapIndexed { index, p ->
            if (index > 0 && p.totalScore != sorted[index - 1].totalScore) {
                currentRank = index + 1
            }
            PlayerResult(
                id = p.id,
                name = p.name,
                colorHex = p.colorHex,
                totalScore = p.totalScore,
                rank = currentRank,
                isWinner = p.totalScore == bestScore
            )
        }
    }

    /** Changes a player's name and/or colour mid-game; scores stay with the same player. Prepares the new name's voice. */
    fun editPlayer(playerId: Int, newName: String, newColor: Long) {
        val clean = newName.trim().take(30)
        val state = _uiState.value
        if (clean.isEmpty() || state.isGameFinished) return
        val current = state.players.firstOrNull { it.id == playerId } ?: return
        if (current.name == clean && current.colorHex == newColor) return
        val updated = state.players.map {
            if (it.id != playerId) it
            else it.copy(name = clean, colorHex = newColor, phoneticName = if (it.name == clean) it.phoneticName else "")
        }
        _uiState.update { it.copy(players = updated) }
        com.example.data.repository.GameSessionManager.setPlayers(updated, resetTurnToFirst = false)
        repository.saveLastPlayerNames(updated.map { it.name })
        persistState(updated, state.rounds, state.scoringRule, false)
        if (current.name != clean) preparePlayerNames(listOf(clean))
    }

    private fun calculatePlayerTotals(players: List<Player>, rounds: List<RoundEntry>): List<Player> {
        return players.map { player ->
            val sum = rounds.sumOf { r -> r.scores[player.id] ?: 0 }
            player.copy(totalScore = sum)
        }
    }

    private fun persistState(players: List<Player>, rounds: List<RoundEntry>, rule: ScoringRule, finished: Boolean) {
        enqueueWrite {
            repository.saveActiveGame(
                ActiveGameState(
                    players = players,
                    rounds = rounds,
                    scoringRule = rule,
                    isFinished = finished
                )
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        nameJobs.values.forEach { it.cancel() }
        pendingWrites.close()
        speechManager.shutdown()
        com.example.audio.PhoneVoice.stop()
        soundPlayer.release()
    }
}
