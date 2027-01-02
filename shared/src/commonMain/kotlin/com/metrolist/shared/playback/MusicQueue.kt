package com.metrolist.shared.playback

import com.metrolist.shared.model.SongItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlin.random.Random
import kotlin.time.Clock

enum class ShuffleMode {
    OFF,
    STANDARD,
    SMART,
    LESS_REPEAT,
}

data class MusicQueueEntry(
    val key: Long,
    val song: SongItem,
)

data class MusicQueueState(
    val entries: List<MusicQueueEntry> = emptyList(),
    val currentIndex: Int = -1,
    val playbackQueueSize: Int = entries.size,
    val hasQueueContinuation: Boolean = false,
) {
    fun promotedSuggestion(index: Int): SongItem? {
        val song = entries.getOrNull(index)?.song ?: return null
        if (index <= currentIndex || !song.queueSourceTitle.isRecommendedQueueSource()) return null
        return song.asManuallyAddedQueueItem()
    }
}

class MusicQueue {
    private class Entry(
        val key: Long,
        var song: SongItem,
    ) {
        var published = MusicQueueEntry(key, song)

        fun publish(): MusicQueueEntry {
            if (published.song !== song) published = MusicQueueEntry(key, song)
            return published
        }
    }

    var recommendationsSongsOnly: Boolean = false
        private set

    private var queueIdentity = Any()
    private var nextEntryKey = 0L
    private val _items = MutableStateFlow<List<SongItem>>(emptyList())
    val items: StateFlow<List<SongItem>> = _items.asStateFlow()
    val songs: StateFlow<List<SongItem>> = items

    private val _snapshots = MutableStateFlow(MusicQueueSnapshot())
    val snapshots: StateFlow<MusicQueueSnapshot> = _snapshots.asStateFlow()

    private val _currentIndex = MutableStateFlow(-1)
    val currentIndex: StateFlow<Int> = _currentIndex.asStateFlow()

    private val _state = MutableStateFlow(MusicQueueState())

    val state: StateFlow<MusicQueueState> = _state.asStateFlow()

    private var displayedEntries = emptyList<Entry>()
    private var originalEntries = emptyList<Entry>()
    private val _shuffleEnabled = MutableStateFlow(false)
    val shuffleEnabled: StateFlow<Boolean> = _shuffleEnabled.asStateFlow()
    private val _shuffleMode = MutableStateFlow(ShuffleMode.OFF)
    val shuffleMode: StateFlow<ShuffleMode> = _shuffleMode.asStateFlow()
    private var lessRepeatPlayCounts: Map<String, Long> = emptyMap()
    private var lessRepeatLastUsed: Map<String, Long> = emptyMap()

    private fun setShuffleState(mode: ShuffleMode) {
        _shuffleMode.value = mode
        _shuffleEnabled.value = mode != ShuffleMode.OFF
    }

    val isShuffled: Boolean
        get() = _shuffleMode.value != ShuffleMode.OFF

    private fun Entry.isSmartRecommendation(): Boolean = song.queueSourceTitle.isSmartShuffleQueueSource()

    private fun canonicalEntries(): List<Entry> = originalEntries.filterNot { it.isSmartRecommendation() }

    fun snapshot(): MusicQueueSnapshot = _snapshots.value.also { it.undoIdentity = queueIdentity }

    fun restore(snapshot: MusicQueueSnapshot) {
        val hasOccurrenceKeys = snapshot.displayedEntryKeys?.size == snapshot.displayedItems.size
        queueIdentity = snapshot.undoIdentity.takeIf { hasOccurrenceKeys } ?: Any()
        val normalized = snapshot.forRestore(true)
        recommendationsSongsOnly = normalized.recommendationsSongsOnly
        val originalKeys =
            normalized.displayedEntryKeys
                ?.takeIf { queueIdentity === normalized.undoIdentity && it.size == normalized.displayedItems.size }
                ?.let { keys ->
                    LongArray(normalized.originalItems.size) { -1L }.also { byOriginalIndex ->
                        normalized.originalIndices.forEachIndexed { displayedIndex, originalIndex ->
                            byOriginalIndex[originalIndex] = keys[displayedIndex]
                        }
                    }
                }
        val original =
            normalized.originalItems.mapIndexed { index, song ->
                val key = originalKeys?.get(index)?.takeIf { it >= 0L } ?: nextEntryKey++
                nextEntryKey = maxOf(nextEntryKey, key + 1L)
                Entry(key, song)
            }
        val displayed = normalized.originalIndices.map(original::get)
        originalEntries = original.filterNot { it.song.isUnavailable }
        displayedEntries = displayed.filterNot { it.song.isUnavailable }
        lessRepeatPlayCounts = emptyMap()
        lessRepeatLastUsed = emptyMap()
        setShuffleState(
            if (!normalized.isShuffled || displayedEntries.isEmpty()) {
                ShuffleMode.OFF
            } else {
                normalized.shuffleMode.takeUnless { it == ShuffleMode.OFF } ?: ShuffleMode.STANDARD
            },
        )
        val playableIndex =
            if (normalized.currentIndex < 0) {
                -1
            } else {
                displayed.take(normalized.currentIndex).count { !it.song.isUnavailable }
            }
        publishItems(playableIndex.coerceAtMost(displayedEntries.lastIndex))
    }

    fun setQueue(
        songs: List<SongItem>,
        startIndex: Int = 0,
        recommendationsSongsOnly: Boolean = false,
    ) {
        queueIdentity = Any()
        this.recommendationsSongsOnly = recommendationsSongsOnly
        val playableSongs = songs.filterNot { it.isUnavailable }
        originalEntries = playableSongs.map { Entry(nextEntryKey++, it) }
        displayedEntries = originalEntries
        lessRepeatPlayCounts = emptyMap()
        lessRepeatLastUsed = emptyMap()
        setShuffleState(ShuffleMode.OFF)
        val selectedIndex = startIndex.coerceIn(-1, songs.lastIndex)
        val playableIndex = if (selectedIndex < 0) -1 else songs.take(selectedIndex).count { !it.isUnavailable }
        publishItems(playableIndex.coerceAtMost(playableSongs.lastIndex))
    }

    internal fun syncQueue(
        songs: List<SongItem>,
        index: Int,
        persistentShuffle: Boolean,
        legacyShuffle: Boolean = false,
    ) {
        val playableSongs = songs.filterNot { it.isUnavailable }
        val playableIndex = if (index < 0) -1 else songs.take(index).count { !it.isUnavailable }.coerceAtMost(playableSongs.lastIndex)
        val current = _items.value
        if (playableSongs.take(current.size) == current) {
            addToQueue(playableSongs.drop(current.size))
            skipTo(playableIndex)
        } else {
            val wasShuffled = isShuffled && persistentShuffle
            setQueue(playableSongs, playableIndex)
            if (wasShuffled && songs.isNotEmpty()) toggleShuffle(legacyShuffle = legacyShuffle)
        }
    }

    fun peekNext(): SongItem? = _items.value.getOrNull(_currentIndex.value + 1)

    fun getNext(): SongItem? = skipTo(_currentIndex.value + 1)

    fun next(): SongItem? = getNext()

    fun getPrevious(): SongItem? = skipTo(_currentIndex.value - 1)

    fun previous(): SongItem? = getPrevious()

    fun hasPrevious(): Boolean = _currentIndex.value > 0

    fun currentItem(): SongItem? = _items.value.getOrNull(_currentIndex.value)

    fun currentSong(): SongItem? = currentItem()

    fun updateCurrentDuration(
        durationSeconds: Long,
        expectedSong: SongItem? = currentItem(),
    ): SongItem? {
        if (durationSeconds <= 0L) return null
        val entry = displayedEntries.getOrNull(_currentIndex.value) ?: return null
        // StateFlow can retain an equal published instance after restoring a snapshot.
        val current = currentItem() ?: return null
        if (current !== expectedSong || (current.duration ?: 0L) > 0L) return null
        entry.song = current.copy(duration = durationSeconds)
        publishItems()
        return entry.song
    }

    fun replaceCurrent(song: SongItem): SongItem? {
        val entry = displayedEntries.getOrNull(_currentIndex.value) ?: return null
        val previous = entry.song
        entry.song = song
        publishItems()
        return previous
    }

    fun skipTo(index: Int): SongItem? {
        val song = _items.value.getOrNull(index) ?: return null
        _currentIndex.value = index
        _state.value = _state.value.copy(currentIndex = index)
        publishSnapshot()
        return song
    }

    fun appendPage(songs: List<SongItem>) {
        if (songs.isEmpty()) return
        val entries = songs.filterNot { it.isUnavailable }.map { Entry(nextEntryKey++, it) }
        originalEntries = originalEntries + entries
        displayedEntries =
            if (isShuffled) {
                // Inserting each song at a random upcoming position keeps later pages mixed with the loaded ones.
                displayedEntries.toMutableList().apply {
                    val start = (_currentIndex.value + 1).coerceIn(0, size)
                    val firstUpcoming = start + pendingManualEntries().size
                    var limit = size
                    while (limit > firstUpcoming && this[limit - 1].song.queueSourceTitle.isRecommendationGeneratedQueueSource()) {
                        limit--
                    }
                    entries.forEach {
                        add(Random.nextInt(firstUpcoming, limit + 1), it)
                        limit++
                    }
                }
            } else {
                displayedEntries + entries
            }
        publishItems()
    }

    fun addToQueue(
        songs: List<SongItem>,
        preventDuplicates: Boolean = false,
        insertIndex: Int? = null,
    ) {
        val playableSongs = songs.filterNot { it.isUnavailable }
        var insertAt = (insertIndex ?: displayedEntries.size).coerceIn(0, displayedEntries.size)
        if (preventDuplicates) {
            val songIds = playableSongs.mapTo(mutableSetOf()) { it.id }
            val current = displayedEntries.getOrNull(_currentIndex.value)
            insertAt -= displayedEntries.take(insertAt).count { it !== current && it.song.id in songIds }
            removeSongs(songIds, keepCurrent = true)
        }
        val currentId = currentItem()?.id
        val newSongs = if (preventDuplicates) playableSongs.distinctBy { it.id }.filterNot { it.id == currentId } else playableSongs
        if (newSongs.isEmpty()) return
        val entries = newSongs.map { Entry(nextEntryKey++, it) }
        displayedEntries = displayedEntries.toMutableList().apply { addAll(insertAt, entries) }
        originalEntries = originalEntries.toMutableList().apply { addAll(if (isShuffled) size else insertAt, entries) }
        publishItems(_currentIndex.value + if (insertAt <= _currentIndex.value) entries.size else 0)
    }

    fun addToQueue(
        song: SongItem,
        preventDuplicates: Boolean = false,
        insertIndex: Int? = null,
    ) = addToQueue(listOf(song), preventDuplicates, insertIndex)

    fun playNext(
        songs: List<SongItem>,
        preventDuplicates: Boolean = false,
    ) {
        val playableSongs = songs.filterNot { it.isUnavailable }
        if (preventDuplicates) removeSongs(playableSongs.mapTo(mutableSetOf()) { it.id }, keepCurrent = true)
        val current = displayedEntries.getOrNull(_currentIndex.value)
        val newSongs = if (preventDuplicates) playableSongs.distinctBy { it.id }.filterNot { it.id == current?.song?.id } else playableSongs
        if (newSongs.isEmpty()) return
        val entries = newSongs.map { Entry(nextEntryKey++, it) }
        val insertAt = (_currentIndex.value + 1).coerceIn(0, displayedEntries.size)
        val originalInsertAt = if (isShuffled) originalEntries.indexOf(current) + 1 else insertAt
        displayedEntries = displayedEntries.toMutableList().apply { addAll(insertAt, entries) }
        originalEntries = originalEntries.toMutableList().apply { addAll(originalInsertAt, entries) }
        publishItems()
    }

    fun playNext(
        song: SongItem,
        preventDuplicates: Boolean = false,
    ) = playNext(listOf(song), preventDuplicates)

    fun move(
        from: Int,
        to: Int,
        updatedItem: SongItem? = null,
    ) {
        if (from !in displayedEntries.indices || to !in displayedEntries.indices) return
        if (from == to && updatedItem == null) return
        val current = displayedEntries.getOrNull(_currentIndex.value)
        val moved = displayedEntries[from]
        if (updatedItem != null) moved.song = updatedItem
        displayedEntries = displayedEntries.toMutableList().apply { add(to, removeAt(from)) }
        if (!isShuffled) originalEntries = displayedEntries
        publishItems(displayedEntries.indexOf(current))
    }

    fun reorder(order: List<Int>) {
        if (order.size != displayedEntries.size || order.toSet() != displayedEntries.indices.toSet()) return
        val current = displayedEntries.getOrNull(_currentIndex.value)
        displayedEntries = order.map(displayedEntries::get)
        if (!isShuffled) originalEntries = displayedEntries
        publishItems(displayedEntries.indexOf(current))
    }

    fun updateItems(updates: Map<Int, SongItem>) {
        if (updates.isEmpty()) return
        updates.forEach { (index, song) -> displayedEntries.getOrNull(index)?.song = song }
        publishItems()
    }

    fun replaceUpcomingQueue(songs: List<SongItem>) {
        val prefix = displayedEntries.take((_currentIndex.value + 1).coerceAtLeast(0))
        val retained = prefix.toSet()
        val entries = songs.filterNot { it.isUnavailable }.map { Entry(nextEntryKey++, it) }
        displayedEntries = prefix + entries
        originalEntries = originalEntries.filter { it in retained } + entries
        publishItems()
    }

    fun removeAt(
        indices: Set<Int>,
        advanceCurrentToSuccessor: Boolean = false,
        successorIndex: Int? = null,
    ): QueueRemoval? {
        val validIndices = indices.filter { it in displayedEntries.indices }.sorted()
        if (validIndices.isEmpty()) return null
        val previousCurrentIndex = _currentIndex.value
        val originalIndices = originalEntries.withIndex().associate { it.value to it.index }
        val removedEntries = validIndices.map(displayedEntries::get).toSet()
        val successorEntry = successorIndex?.takeIf { it in displayedEntries.indices && it !in validIndices }?.let(displayedEntries::get)
        val removed = validIndices.map { IndexedQueueItem(it, displayedEntries[it].song) }
        val removedOriginal =
            validIndices.map { index ->
                val entry = displayedEntries[index]
                IndexedQueueItem(originalIndices.getValue(entry), entry.song)
            }
        displayedEntries = displayedEntries.filterNot { it in removedEntries }
        originalEntries = originalEntries.filterNot { it in removedEntries }
        val removedIndexSet = validIndices.toHashSet()
        val currentIndex =
            if (advanceCurrentToSuccessor && previousCurrentIndex in removedIndexSet) {
                successorEntry?.let(displayedEntries::indexOf) ?: -1
            } else {
                (previousCurrentIndex - validIndices.count { it < previousCurrentIndex }).coerceIn(-1, displayedEntries.lastIndex)
            }
        publishItems(currentIndex)
        return QueueRemoval(removed, removedOriginal, previousCurrentIndex, _currentIndex.value, isShuffled).also {
            it.undoIdentity = queueIdentity
            it.autoAdvancedEntryKey = successorEntry?.key
        }
    }

    fun removeQueueItem(index: Int) {
        removeAt(setOf(index))
    }

    fun restore(removals: List<QueueRemoval>) {
        removals.asReversed().forEach(::restore)
    }

    fun restore(removal: QueueRemoval) {
        if (removal.undoIdentity !== queueIdentity || removal.items.size != removal.originalItems.size) return
        val entries = removal.items.map { Entry(nextEntryKey++, it.song) }
        val currentIndexBeforeRestore = _currentIndex.value
        val current = displayedEntries.getOrNull(currentIndexBeforeRestore)
        val restoredItems = if (isShuffled) removal.items else removal.originalItems
        val restoredCanonical = mergeRestoredEntries(originalEntries, removal.originalItems, entries)
        val restored =
            if (!isShuffled && removal.wasShuffled) {
                val history = removal.items.withIndex().filter { it.value.index <= removal.previousCurrentIndex }
                val prefix =
                    mergeRestoredEntries(
                        displayedEntries.take(currentIndexBeforeRestore + 1),
                        history.map { it.value },
                        history.map { entries[it.index] },
                    )
                val retained = prefix.toSet()
                prefix + restoredCanonical.filterNot { it in retained }
            } else {
                mergeRestoredEntries(displayedEntries, restoredItems, entries)
            }
        val shiftedCurrentIndex = restored.indexOf(current)
        displayedEntries = restored
        val currentIndex =
            if (isShuffled == removal.wasShuffled &&
                (
                    removal.autoAdvancedEntryKey?.let { current?.key == it }
                        ?: (currentIndexBeforeRestore == removal.currentIndexAfterRemoval)
                )
            ) {
                removal.previousCurrentIndex
            } else {
                shiftedCurrentIndex
            }.coerceIn(-1, restored.lastIndex)
        originalEntries = if (isShuffled) restoredCanonical else restored
        publishItems(currentIndex)
    }

    private fun mergeRestoredEntries(
        retained: List<Entry>,
        positions: List<IndexedQueueItem>,
        entries: List<Entry>,
    ): List<Entry> =
        buildList(retained.size + entries.size) {
            var retainedIndex = 0
            positions.withIndex().sortedBy { it.value.index }.forEach { (index, item) ->
                while (size < item.index && retainedIndex < retained.size) add(retained[retainedIndex++])
                add(entries[index])
            }
            while (retainedIndex < retained.size) add(retained[retainedIndex++])
        }

    fun removeSongs(
        songIds: Set<String>,
        keepCurrent: Boolean = true,
    ) {
        if (songIds.isEmpty()) return
        val current = displayedEntries.getOrNull(_currentIndex.value)
        val removed = displayedEntries.filter { it.song.id in songIds && (!keepCurrent || it !== current) }.toSet()
        if (removed.isEmpty()) return
        val successorIndex = displayedEntries.take(_currentIndex.value.coerceAtLeast(0)).count { it !in removed }
        displayedEntries = displayedEntries.filterNot { it in removed }
        originalEntries = originalEntries.filterNot { it in removed }
        publishItems(if (current in removed) successorIndex - 1 else displayedEntries.indexOf(current))
    }

    fun restoreShuffleMode(enabled: Boolean) {
        if (!enabled && isShuffled) {
            setShuffleMode(ShuffleMode.OFF)
        } else if (enabled && !isShuffled && displayedEntries.isNotEmpty()) {
            setShuffleState(ShuffleMode.STANDARD)
            publishSnapshot()
        }
    }

    private fun pendingManualEntries(): List<Entry> =
        displayedEntries.drop(_currentIndex.value + 1).takeWhile { it.song.queueSourceTitle == QUEUE_SOURCE_ADDED_MANUALLY }

    fun toggleShuffle(
        preserveHistory: Boolean = true,
        legacyShuffle: Boolean = false,
    ) {
        if (displayedEntries.isEmpty()) return
        if (legacyShuffle && isShuffled && displayedEntries.none { it.isSmartRecommendation() } && pendingManualEntries().isEmpty()) {
            val current = displayedEntries.getOrNull(_currentIndex.value)
            displayedEntries = originalEntries
            setShuffleState(ShuffleMode.OFF)
            publishItems(displayedEntries.indexOf(current))
            return
        }
        setShuffleMode(
            mode = if (isShuffled) ShuffleMode.OFF else ShuffleMode.STANDARD,
            preserveHistory = preserveHistory && !legacyShuffle,
        )
    }

    fun setShuffleMode(
        mode: ShuffleMode,
        preserveHistory: Boolean = true,
        recommendations: List<SongItem> = emptyList(),
        playCounts: Map<String, Long> = emptyMap(),
        lastUsed: Map<String, Long> = emptyMap(),
    ) {
        if (displayedEntries.isEmpty()) {
            setShuffleState(ShuffleMode.OFF)
            publishSnapshot()
            return
        }
        if (mode == ShuffleMode.OFF && !isShuffled) return
        val index = _currentIndex.value
        val history =
            if (preserveHistory || isShuffled) {
                displayedEntries.take(index + 1)
            } else {
                listOfNotNull(displayedEntries.getOrNull(index))
            }
        val prefix = history + pendingManualEntries()
        val retained = prefix.toSet()
        val canonical = canonicalEntries()
        val addingRecommendations = mode == ShuffleMode.SMART && _shuffleMode.value == mode && recommendations.isNotEmpty()
        val source = if (addingRecommendations) displayedEntries.filterNot { it.isSmartRecommendation() } else canonical
        val remaining = source.filterNot { it in retained }
        val (generated, playlist) = remaining.partition { it.song.queueSourceTitle.isRecommendationGeneratedQueueSource() }
        val upcoming =
            when (mode) {
                ShuffleMode.OFF -> {
                    remaining
                }

                ShuffleMode.STANDARD -> {
                    playlist.shuffled() + generated
                }

                ShuffleMode.LESS_REPEAT -> {
                    rankLessRepeated(playlist, playCounts, lastUsed) + generated
                }

                ShuffleMode.SMART -> {
                    val unavailableIds = (prefix + remaining).mapTo(mutableSetOf()) { it.song.id }
                    val smartEntries =
                        if (recommendations.isEmpty()) {
                            displayedEntries.drop(index + 1).filter { it.isSmartRecommendation() && unavailableIds.add(it.song.id) }
                        } else {
                            recommendations
                                .filter { song ->
                                    song.id.isNotBlank() &&
                                        !song.isUnavailable &&
                                        !song.queueSourceTitle.isRecommendationGeneratedQueueSource() &&
                                        unavailableIds.add(song.id)
                                }.map { song -> Entry(nextEntryKey++, song.copy(queueSourceTitle = QUEUE_SOURCE_SMART_SHUFFLE)) }
                        }
                    val order = if (addingRecommendations) playlist else playlist.shuffled()
                    interleaveSmartRecommendations(order, smartEntries) + generated
                }
            }
        lessRepeatPlayCounts = if (mode == ShuffleMode.LESS_REPEAT) playCounts else emptyMap()
        lessRepeatLastUsed = if (mode == ShuffleMode.LESS_REPEAT) lastUsed else emptyMap()
        displayedEntries = prefix + upcoming
        // Occurrence indices must include the current song and history even when either came from Smart Shuffle.
        originalEntries =
            if (mode == ShuffleMode.OFF) {
                displayedEntries
            } else {
                canonical + displayedEntries.filter { it.isSmartRecommendation() }
            }
        setShuffleState(mode)
        publishItems(history.lastIndex)
    }

    fun reshuffleQueue() {
        setShuffleMode(
            mode = if (isShuffled) _shuffleMode.value else ShuffleMode.STANDARD,
            playCounts = lessRepeatPlayCounts,
            lastUsed = lessRepeatLastUsed,
        )
    }

    private fun rankLessRepeated(
        entries: List<Entry>,
        playCounts: Map<String, Long>,
        lastUsed: Map<String, Long>,
    ): List<Entry> {
        val nowMs = Clock.System.now().toEpochMilliseconds()
        return entries.shuffled().sortedBy { entry ->
            val playCount = playCounts[entry.song.id] ?: 0L
            val lastPlayed = lastUsed[entry.song.id] ?: 0L
            val recencyPenalty =
                when {
                    lastPlayed <= 0L -> 0.0
                    nowMs - lastPlayed < 7L * 24L * 60L * 60L * 1000L -> 10.0
                    nowMs - lastPlayed < 30L * 24L * 60L * 60L * 1000L -> 3.0
                    else -> 1.0
                }
            playCount * 5.0 + recencyPenalty
        }
    }

    private fun interleaveSmartRecommendations(
        playlistEntries: List<Entry>,
        recommendations: List<Entry>,
    ): List<Entry> {
        if (playlistEntries.isEmpty() || recommendations.isEmpty()) return playlistEntries
        val selectedRecommendations = recommendations.take(maxOf(1, playlistEntries.size / 2))
        val result = ArrayList<Entry>(playlistEntries.size + selectedRecommendations.size)
        var recommendationIndex = 0
        for ((index, entry) in playlistEntries.withIndex()) {
            result.add(entry)
            if (recommendationIndex >= selectedRecommendations.size) continue
            val target =
                ((recommendationIndex + 1) * playlistEntries.size / (selectedRecommendations.size + 1))
                    .coerceAtLeast(1)
            if (index + 1 >= target) {
                result.add(selectedRecommendations[recommendationIndex])
                recommendationIndex++
            }
        }
        while (recommendationIndex < selectedRecommendations.size) {
            result.add(selectedRecommendations[recommendationIndex])
            recommendationIndex++
        }
        return result
    }

    private fun publishItems(index: Int = _currentIndex.value) {
        val entries = displayedEntries.map { it.publish() }
        _items.value = entries.map { it.song }
        _currentIndex.value = index
        _state.value = MusicQueueState(entries, index)
        val originalIndices = originalEntries.withIndex().associate { it.value to it.index }
        _snapshots.value =
            MusicQueueSnapshot(
                displayedItems = _items.value,
                originalItems = originalEntries.map { it.song },
                originalIndices = displayedEntries.map(originalIndices::getValue),
                currentIndex = index,
                isShuffled = isShuffled,
                recommendationsSongsOnly = recommendationsSongsOnly,
                shuffleMode = _shuffleMode.value,
            ).also {
                it.undoIdentity = queueIdentity
                it.displayedEntryKeys = displayedEntries.map { entry -> entry.key }
            }
    }

    private fun publishSnapshot() {
        _snapshots.value =
            _snapshots.value
                .copy(
                    currentIndex = _currentIndex.value,
                    isShuffled = isShuffled,
                    shuffleMode = _shuffleMode.value,
                ).also {
                    it.undoIdentity = queueIdentity
                    it.displayedEntryKeys = displayedEntries.map { entry -> entry.key }
                }
    }
}

private fun <T> List<T>.hasSameOccurrencesAs(other: List<T>): Boolean =
    size == other.size && groupingBy { it }.eachCount() == other.groupingBy { it }.eachCount()

@Serializable
data class MusicQueueSnapshot(
    val displayedItems: List<SongItem> = emptyList(),
    val originalItems: List<SongItem> = emptyList(),
    val currentIndex: Int = -1,
    val isShuffled: Boolean = false,
    val originalIndices: List<Int> = emptyList(),
    val recommendationsSongsOnly: Boolean = false,
    val shuffleMode: ShuffleMode = if (isShuffled) ShuffleMode.STANDARD else ShuffleMode.OFF,
) {
    @Transient
    internal var undoIdentity: Any? = null

    @Transient
    internal var displayedEntryKeys: List<Long>? = null

    fun forRestore(rememberShuffle: Boolean): MusicQueueSnapshot {
        val canonical = originalItems.takeIf { it.hasSameOccurrencesAs(displayedItems) } ?: displayedItems
        val indices =
            originalIndices.takeIf { indices ->
                canonical === originalItems && indices.size == displayedItems.size &&
                    indices.toSet().size == canonical.size &&
                    indices.indices.all { canonical.getOrNull(indices[it]) == displayedItems[it] }
            } ?: run {
                val occurrences = canonical.withIndex().groupBy({ it.value }, { it.index }).mapValues { ArrayDeque(it.value) }
                displayedItems.map { occurrences.getValue(it).removeFirst() }
            }
        val index = currentIndex.coerceIn(-1, displayedItems.lastIndex)
        if (!rememberShuffle && isShuffled && displayedItems.isNotEmpty()) {
            val history = indices.take(index + 1)
            val manual = indices.drop(index + 1).takeWhile { canonical[it].queueSourceTitle == QUEUE_SOURCE_ADDED_MANUALLY }
            val prefix = history + manual
            val retained = prefix.toSet()
            val orderedIndices =
                prefix + canonical.indices.filterNot { it in retained || canonical[it].queueSourceTitle.isSmartShuffleQueueSource() }
            val ordered = orderedIndices.map(canonical::get)
            return copy(
                displayedItems = ordered,
                originalItems = ordered,
                originalIndices = ordered.indices.toList(),
                currentIndex = index,
                isShuffled = false,
                shuffleMode = ShuffleMode.OFF,
            ).also {
                it.undoIdentity = undoIdentity
                it.displayedEntryKeys =
                    displayedEntryKeys?.takeIf { keys -> keys.size == indices.size }?.let { keys ->
                        val keyByIndex = indices.zip(keys).toMap()
                        orderedIndices.map(keyByIndex::getValue)
                    }
            }
        }
        return copy(
            originalItems = canonical,
            originalIndices = indices,
            currentIndex = index,
            isShuffled = isShuffled && displayedItems.isNotEmpty(),
            shuffleMode =
                if (isShuffled && displayedItems.isNotEmpty()) {
                    shuffleMode.takeUnless { it == ShuffleMode.OFF } ?: ShuffleMode.STANDARD
                } else {
                    ShuffleMode.OFF
                },
        ).also {
            it.undoIdentity = undoIdentity
            it.displayedEntryKeys = displayedEntryKeys?.takeIf { keys -> keys.size == displayedItems.size }
        }
    }
}

data class IndexedQueueItem(
    val index: Int,
    val song: SongItem,
)

data class QueueRemoval(
    val items: List<IndexedQueueItem>,
    val originalItems: List<IndexedQueueItem>,
    val previousCurrentIndex: Int,
    val currentIndexAfterRemoval: Int,
    val wasShuffled: Boolean,
) {
    internal var undoIdentity: Any? = null
    internal var autoAdvancedEntryKey: Long? = null
}
