@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package id.brekay.music

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.InterruptedIOException

// A single representation, scoped to one song. Keep the MP4/WebM header when
// rotating the compressed keyframes. Neither network I/O nor decoding holds the lock.
internal class VideoBuffer(private val videoUrl: String, private val maxPages: Int) {
    companion object { const val PAGE = 32 * 1024 }
    private class Page {
        val bytes = ByteArray(PAGE)
        var from = PAGE
        var end = 0
    }
    private val pages = LinkedHashMap<Long, Page>(maxPages, .75f, true)
    @Volatile private var size = C.LENGTH_UNSET.toLong()
    @Volatile private var closed = false
    val allocatedBytes get() = synchronized(this) { pages.size * PAGE }

    @Synchronized fun discard() {
        closed = true
        pages.clear()
    }

    @Synchronized private fun put(position: Long, input: ByteArray, offset: Int, length: Int) {
        if (closed) return
        var done = 0
        while (done < length) {
            val index = (position + done) / PAGE
            val start = ((position + done) % PAGE).toInt()
            val count = minOf(PAGE - start, length - done)
            val page = pages[index] ?: run {
                val slot = if (pages.size < maxPages) Page() else {
                    val oldest = pages.keys.firstOrNull { it >= 4 } ?: pages.keys.first()
                    requireNotNull(pages.remove(oldest))
                }
                slot.from = PAGE
                slot.end = 0
                pages[index] = slot
                slot
            }
            // Two disjoint ranges in one page must never expose the gap between them.
            if (start > page.end || start + count < page.from) {
                page.from = start
                page.end = start + count
            } else {
                page.from = minOf(page.from, start)
                page.end = maxOf(page.end, start + count)
            }
            input.copyInto(page.bytes, start, offset + done, offset + done + count)
            done += count
        }
    }

    @Synchronized private fun get(position: Long, output: ByteArray, offset: Int, length: Int): Int {
        val page = pages[position / PAGE] ?: return 0
        val start = (position % PAGE).toInt()
        if (start !in page.from until page.end) return 0
        val count = minOf(page.end - start, length)
        page.bytes.copyInto(output, offset, start, start + count)
        return count
    }

    // Only the preload worker gets a budget. The player always has unrestricted
    // access to its regular upstream for uncached ranges and other resolutions.
    class Budget(val limit: Int, val allowed: () -> Boolean) {
        var used = 0
    }

    fun factory(upstream: DataSource.Factory, budget: Budget? = null) = DataSource.Factory {
        Reader(upstream.createDataSource(), budget)
    }

    private inner class Reader(private val upstream: DataSource, private val budget: Budget?) :
        DataSource by upstream {
        private var spec: DataSpec? = null
        private var read = 0L
        private var length = C.LENGTH_UNSET.toLong()
        private var connected = false
        private var eligible = false

        override fun open(dataSpec: DataSpec): Long {
            spec = dataSpec
            read = 0
            eligible = dataSpec.uri.toString() == videoUrl
            val known = if (eligible) size else C.LENGTH_UNSET.toLong()
            length = when {
                known >= 0 -> {
                    val remaining = (known - dataSpec.position).coerceAtLeast(0)
                    if (dataSpec.length < 0) remaining else minOf(remaining, dataSpec.length)
                }
                eligible && allocatedBytes > 0 -> dataSpec.length
                else -> connect()
            }
            return length
        }

        private fun checkBudget() {
            if (budget != null && (closed || budget.used >= budget.limit || !budget.allowed() ||
                    Thread.currentThread().isInterrupted)) throw InterruptedIOException("Video preload stopped")
        }

        private fun connect(): Long {
            checkBudget()
            val request = requireNotNull(spec).subrange(read)
            connected = true
            val bytes = upstream.open(request)
            if (eligible && request.length < 0 && bytes >= 0) size = request.position + bytes
            return bytes
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (this.length >= 0 && read >= this.length) return C.RESULT_END_OF_INPUT
            val position = requireNotNull(spec).position + read
            var count = if (this.length < 0) length else minOf(length.toLong(), this.length - read).toInt()
            if (eligible && !connected) {
                val hit = get(position, buffer, offset, count)
                if (hit > 0) {
                    read += hit
                    return hit
                }
            }
            checkBudget()
            if (!connected) connect()
            if (budget != null) count = minOf(count, budget.limit - budget.used)
            val n = upstream.read(buffer, offset, count)
            if (n > 0) {
                if (budget != null) {
                    budget.used += n
                    if (eligible) put(position, buffer, offset, n)
                }
                read += n
            }
            return n
        }

        override fun getUri(): Uri? = if (connected) upstream.uri else spec?.uri
        override fun close() {
            spec = null
            if (connected) {
                connected = false
                upstream.close()
            }
        }
    }
}
