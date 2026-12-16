package com.spaceapp.triwindowchronos.content

import android.content.Context
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelFormat
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Loads our custom Blender-authored PBR .glb models asynchronously off the main thread.
 * Every .glb is exported in exact real-world meters with bottom-center pivot (0, 0, 0)
 * baked into vertices, eliminating bounding-box guesswork and spatial misplacement.
 */
internal object ModelLibrary {
    private val loadMutex = Mutex()
    private val templates = mutableMapOf<String, Entity>()

    suspend fun loadInstance(
        context: Context,
        fileName: String,
        scale: Float = 1.0f,
    ): Entity? {
        val template = getOrLoadTemplate(context, fileName) ?: return null
        val cloned = runCatching {
            template.clone(Entity.CloneOptions(recursive = true, shouldShareMaterialInstance = true))
        }.getOrNull() ?: loadFresh(context, fileName) ?: return null

        val wrapper = Entity()
        if (scale != 1.0f) {
            cloned.components[TransformComponent::class.java]?.setScaleVector(Vector3(scale))
        }
        wrapper.addChild(cloned)
        return wrapper
    }

    private suspend fun getOrLoadTemplate(context: Context, fileName: String): Entity? {
        templates[fileName]?.let { return it }
        return loadMutex.withLock {
            templates[fileName]?.let { return it }
            loadFresh(context, fileName)?.also { loaded ->
                templates[fileName] = loaded
            }
        }
    }

    private suspend fun loadFresh(context: Context, fileName: String): Entity? =
        withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open("models/$fileName").use { stream ->
                    Entity.loadSuspend(stream, ModelFormat.GLTF)
                }
            }.getOrNull()
        }
}
