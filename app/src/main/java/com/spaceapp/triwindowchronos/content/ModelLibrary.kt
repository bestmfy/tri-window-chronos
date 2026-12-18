package com.spaceapp.triwindowchronos.content

import android.content.Context
import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelFormat
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Read bundled models on IO. Spatial dispatches the native part of loadSuspend to Main.
 * Every .glb is exported in exact real-world meters with bottom-center pivot (0, 0, 0)
 * baked into vertices, eliminating bounding-box guesswork and spatial misplacement.
 */
internal object ModelLibrary {
    private val templates = ModelTemplateCache<Entity>()

    suspend fun prepare(context: Context, files: Set<String>, progress: (Int, Int) -> Unit) {
        templates.prepare(files, { loadFresh(context, it) }, progress)
    }

    suspend fun loadInstance(
        context: Context,
        fileName: String,
        scale: Float = 1.0f,
    ): Entity? {
        val template = templates.get(fileName) { loadFresh(context, it) } ?: return null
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

    private suspend fun loadFresh(context: Context, fileName: String): Entity? =
        withContext(Dispatchers.IO) {
            try {
                context.assets.open("models/$fileName").use { stream ->
                    Entity.loadSuspend(stream, ModelFormat.GLTF)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("ChronosStage", "Could not load $fileName", failure)
                null
            }
        }
}
