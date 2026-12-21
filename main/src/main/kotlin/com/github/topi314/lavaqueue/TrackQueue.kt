package com.github.topi314.lavaqueue

import com.sedmelluq.discord.lavaplayer.track.AudioTrack

/**
 * Synchronized, since it's touched from REST threads, the player thread and the persistence flush thread.
 * [onChange] is called after every mutation.
 */
class TrackQueue(
    private val onChange: () -> Unit = {},
) {
    private var queue: MutableList<AudioTrack> = mutableListOf()

    @Synchronized
    fun add(track: AudioTrack) {
        queue.add(track)
        onChange()
    }

    @Synchronized
    fun add(index: Int, track: AudioTrack) {
        queue.add(index, track)
        onChange()
    }

    @Synchronized
    fun addAll(tracks: List<AudioTrack>) {
        queue.addAll(tracks)
        onChange()
    }

    @Synchronized
    fun addAll(index: Int, tracks: List<AudioTrack>) {
        queue.addAll(index, tracks)
        onChange()
    }

    @Synchronized
    fun set(tracks: List<AudioTrack>) {
        queue = tracks.toMutableList()
        onChange()
    }

    @Synchronized
    fun set(index: Int, track: AudioTrack) {
        queue[index] = track
        onChange()
    }

    @Synchronized
    fun get(): List<AudioTrack> {
        return queue.toList()
    }

    @Synchronized
    fun get(index: Int): AudioTrack? {
        return queue.getOrNull(index)
    }

    @Synchronized
    fun removeAt(index: Int): AudioTrack {
        return queue.removeAt(index).also { onChange() }
    }

    @Synchronized
    fun removeAt(index: Int, amount: Int) {
        queue.subList(index, index + amount).clear()
        onChange()
    }

    @Synchronized
    fun clear() {
        queue.clear()
        onChange()
    }

    @Synchronized
    fun shuffle() {
        queue.shuffle()
        onChange()
    }

    /** Drops tracks from the front until at most [limit] remain. */
    @Synchronized
    fun keepLast(limit: Int) {
        if (limit <= 0 || queue.size <= limit) {
            return
        }
        queue.subList(0, queue.size - limit).clear()
        onChange()
    }

    @Synchronized
    fun isEmpty(): Boolean {
        return queue.isEmpty()
    }

    @Synchronized
    fun isNotEmpty(): Boolean {
        return queue.isNotEmpty()
    }

    @Synchronized
    fun size(): Int {
        return queue.size
    }

    @Synchronized
    fun next(): AudioTrack? {
        return queue.firstOrNull()
    }

    @Synchronized
    fun removeNext(count: Int = 1): AudioTrack? {
        if (queue.isEmpty()) {
            return null
        }
        onChange()
        if (count > queue.size) {
            queue.clear()
            return null
        }
        return queue.subList(0, count).last().also { queue = queue.drop(count).toMutableList() }
    }

    @Synchronized
    fun last(): AudioTrack? {
        return queue.lastOrNull()
    }

    @Synchronized
    fun removeLast(count: Int = 1): AudioTrack? {
        if (queue.isEmpty()) {
            return null
        }
        onChange()
        if (count > queue.size) {
            queue.clear()
            return null
        }
        return queue.subList(queue.size - count, queue.size).first().also { queue = queue.dropLast(count).toMutableList() }
    }

}
