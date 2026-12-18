package com.spaceapp.triwindowchronos.content

import android.content.Context
import android.graphics.BitmapFactory
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.spaceapp.triwindowchronos.ChronosSession
import com.spaceapp.triwindowchronos.Era
import com.spaceapp.triwindowchronos.RelayLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The play stage and the collectible houses share roof geometry, trim and one cached landscape per chapter. */
internal abstract class CabinScene(private val context: Context) {
    val joinery = Woodwork(context,this)
    protected var primitives: StagePrimitives? = null
    private val sharedMaterials = mutableMapOf<Color4, UnlitMaterial>()
    private val landscapes = mutableMapOf<String, TextureResource>()
    private val windowPaints = mutableMapOf<String, UnlitMaterial>()

    val brassConduit = Color4(0.76f, 0.56f, 0.24f, 1.0f)
    val cranberry = Color4(0.76f, 0.110f, 0.132f, 1f)
    val holly = Color4(0.095f, 0.36f, 0.31f, 1f)
    val midnight = Color4(0.105f, 0.185f, 0.31f, 1f)
    val snow = Color4(0.82f, 0.94f, 1f, 1f)
    val candle = Color4(1f, 0.76f, 0.29f, 1f)

    fun trimFor(era: Era) = when (era) {
        Era.PAST -> cranberry
        Era.PRESENT -> holly
        Era.FUTURE -> midnight
    }

    val timber = Color4(0.395f, 0.197f, 0.135f, 1f)

    /** A memento of each room in the loft. Keep the gameplay surface clear. */
    suspend fun portrait(room: Entity, roomType: RelayLevel) = with(room) {
        box(0f,0.106f,-0.063f,0.15f,0.086f,0.005f,holly)
        val pane = when (roomType) {
            RelayLevel.GEAR -> "foundry"
            RelayLevel.ORCHARD -> "harvest"
            RelayLevel.LIGHT -> "firstlight"
            else -> "winter"
        }
        val mural = landscapes[pane] ?: withContext(Dispatchers.IO) {
            context.assets.open("${pane}_window.jpg").use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 4 })
            }
        }?.let { image ->
            TextureResource.create(image).apply { toGlobal() }.also { landscapes[pane] = it }
        }
        if (mural != null) {
            val paint = windowPaints[pane] ?: UnlitMaterial.create().apply {
                toGlobal()
                setBaseColor(Color4(1f, 1f, 1f, 1f))
                setBaseColorTexture(mural)
            }.also { windowPaints[pane] = it }
            addChild(ModelEntity(checkNotNull(primitives).box, paint).apply {
                move(0f, 0.106f, -0.058f)
                transform.setScaleVector(Vector3(0.144f, 0.080f, 0.002f))
            })
        }
        for (side in listOf(-1f, 1f)) {
            box(side * 0.066f, 0.106f, -0.055f, 0.015f, 0.080f, 0.006f, timber)
            box(0f, 0.106f + side * 0.034f, -0.054f, 0.145f, 0.012f, 0.006f, timber)
        }
        box(0f, 0.066f, -0.058f, 0.155f, 0.004f, 0.016f, brassConduit)

    }

    /** The flower on the fourth puzzle piece returns for the final note at home. */
    fun Entity.keepsakeBloom(x: Float, y: Float, z: Float) = group(x, y, z).apply {
        box(0f, 0.025f, 0f, 0.004f, 0.050f, 0.004f, holly)
        for (s in listOf(-1f, 1f)) box(s * 0.008f, 0.020f, 0f, 0.009f, 0.019f, 0.005f, holly).turn(roll = -46f * s)
        repeat(8) { i ->
            group(0f, 0.052f, 0f).apply {
                turn(roll = i * 45f)
                sphere(0f, 0.015f, 0f, 0.0085f, if (i % 2 == 0) candle else snow)
            }
        }
        sphere(0f, 0.052f, 0.005f, 0.010f, cranberry)
    }

    // On Spatial 6.1.9 a live parent can retain the Kotlin handles of a destroyed
    // subtree. Detach while the branch is valid, then release its native nodes together.
    protected fun Entity.releaseBranch() {
        if (!valid) return
        if (getParent() != null) removeFromParent()
        destroy()
    }

    protected fun releaseCabinArt() {
        joinery.destroy()
        sharedMaterials.values.forEach { runCatching { it.close() } }
        sharedMaterials.clear()
        windowPaints.values.forEach { runCatching { it.close() } }
        windowPaints.clear()
        landscapes.values.forEach { runCatching { it.close() } }
        landscapes.clear()
    }

    /** A small pocket watch occupies the empty stage during a cold load. It is decorative
     * and cannot steal gaze. Loading time never advances the game clock. */
    protected suspend fun prepareStage(
        owner: Entity,
        level: RelayLevel?,
        files: Set<String>,
        session: ChronosSession,
        current: () -> Boolean,
    ) = coroutineScope {
        val clock = owner.group(0f,0f,0f)
        disc(clock,0f,0f,0f,.091f,brassConduit)
        disc(clock,0f,0f,.008f,.084f,midnight)
        clock.box(0f,.096f,0f,.027f,.018f,.024f,brassConduit)
        repeat(12) { i ->
            clock.group(0f,0f,.024f).apply {
                turn(roll=i*30f)
                box(0f,.072f,0f,.005f,if (i%3==0) .014f else .007f,.003f,honey)
            }
        }
        val minute = clock.group(0f,0f,.038f)
        minute.box(0f,.025f,0f,.004f,.068f,.005f,snow)
        val hour = clock.group(0f,0f,.031f)
        hour.box(0f,.015f,0f,.008f,.045f,.004f,honey)
        clock.sphere(0f,0f,.040f,.009f,brassConduit)
        val tick = launch {
            var angle = 0f
            runStageClock({ current() && clock.valid }) { dt ->
                if (!session.stagePaused) {
                    angle -= dt*.18f
                    hour.turn(roll=56f+angle/12f)
                    minute.turn(roll=angle)
                }
            }
        }
        try {
            val models = launch { prepareModels(files,session,current) }
            joinery.prepare(level)
            models.join()
        } finally {
            tick.cancel()
            clock.releaseBranch()
        }
    }

    private suspend fun prepareModels(
        files: Set<String>,
        session: ChronosSession,
        current: () -> Boolean,
    ) {
        ModelLibrary.prepare(context, files) { done, total ->
            if (current()) session.unpackingModels = if (done < total) done to total else null
        }
    }

    suspend fun Entity.placeGlb(
        fileName: String,
        x: Float,
        y: Float,
        z: Float,
        scale: Float = 1.0f,
    ): Entity? {
        val model = ModelLibrary.loadInstance(context, fileName, scale) ?: return null
        model.move(x, y, z)
        addChild(model)
        return model
    }

    fun Entity.group(x: Float, y: Float, z: Float): Entity =
        Entity().also { it.move(x, y, z); addChild(it) }

    fun Entity.box(
        x: Float, y: Float, z: Float,
        w: Float, h: Float, d: Float,
        color: Color4,
    ): ModelEntity = primModel(checkNotNull(primitives).box, color, x, y, z, w, h, d)

    fun Entity.sphere(
        x: Float, y: Float, z: Float,
        radius: Float, color: Color4,
    ): ModelEntity = primModel(checkNotNull(primitives).sphere, color, x, y, z, radius, radius, radius)

    fun Entity.cone(
        x: Float, y: Float, z: Float,
        radius: Float, height: Float, color: Color4,
    ): ModelEntity = primModel(checkNotNull(primitives).cone, color, x, y, z, radius, height, radius)

    protected fun Entity.primModel(
        mesh: MeshResource,
        color: Color4,
        x: Float, y: Float, z: Float,
        sx: Float, sy: Float, sz: Float,
    ): ModelEntity {
        val paint = sharedMaterials.getOrPut(color) {
            UnlitMaterial.create().apply {
                toGlobal()
                setBaseColor(color)
            }
        }
        return ModelEntity(mesh, paint).also { entity ->
            entity.move(x, y, z)
            entity.transform.setScaleVector(Vector3(sx, sy, sz))
            addChild(entity)
        }
    }
}

internal val Entity.transform: TransformComponent
    get() = checkNotNull(components[TransformComponent::class.java])

internal fun Entity.move(x: Float, y: Float, z: Float) {
    transform.setPosition(Vector3(x, y, z))
}

internal fun Entity.turn(pitch: Float = 0f, yaw: Float = 0f, roll: Float = 0f) {
    transform.setEulerAngles(EulerAngles(pitch = pitch, yaw = yaw, roll = roll))
}
