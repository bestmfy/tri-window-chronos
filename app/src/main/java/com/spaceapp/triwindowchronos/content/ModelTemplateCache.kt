package com.spaceapp.triwindowchronos.content

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Keep only one native template per bundled file, even when a new scene opens mid-load. */
internal class ModelTemplateCache<T : Any> {
    private val templates = ConcurrentHashMap<String, T>()
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val permits = Semaphore(4)

    suspend fun get(file: String, load: suspend (String) -> T?): T? {
        currentCoroutineContext().ensureActive()
        templates[file]?.let { return it }
        val value = locks.computeIfAbsent(file) { Mutex() }.withLock {
            templates[file] ?: permits.withPermit {
                currentCoroutineContext().ensureActive()
                // Finish handing an in-flight native handle to the cache. A cancelled
                // scene may not start more loads or attach this handle to an old room.
                withContext(NonCancellable) {
                    load(file)?.also { templates[file] = it }
                }
            }
        }
        currentCoroutineContext().ensureActive()
        return value
    }

    suspend fun prepare(
        files: Set<String>,
        load: suspend (String) -> T?,
        progress: (Int, Int) -> Unit,
    ) = coroutineScope {
        val pending = files.filterNot { templates.containsKey(it) }
        progress(0, pending.size)
        val jobs = pending.map { file -> async { get(file, load) } }
        // Report progress on the calling scene's dispatcher only.
        jobs.forEachIndexed { index, job ->
            job.await()
            progress(index + 1, pending.size)
        }
    }
}
