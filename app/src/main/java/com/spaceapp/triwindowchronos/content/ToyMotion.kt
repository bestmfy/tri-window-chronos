package com.spaceapp.triwindowchronos.content

import com.pico.spatial.core.math.Vector3
import com.spaceapp.triwindowchronos.Era
import com.spaceapp.triwindowchronos.SoundCue
import com.spaceapp.triwindowchronos.Site
import kotlin.math.abs
import kotlin.math.exp

/** Display objects never enter RelayWorld. One toy can leave its day without rewriting another. */
internal enum class Toy(val label: String, val play: String, val height: Float, val width: Float,
                        val scale: Float, val sound: SoundCue) {
    BELL("铜铃", "提起来摇一摇", 0.040f, 0.030f, 1.27f, SoundCue.BELL),
    CUP("瓷杯", "轻捏晃一晃，试试靠近灯火", 0.021f, 0.044f, 1.31f, SoundCue.STEAM),
    LAMP("提灯", "轻捏点亮或吹熄", 0.059f, 0.032f, 0.94f, SoundCue.INTERACT),
    PINWHEEL("纸风车", "拨动叶片，左右都能转", 0.061f, 0.046f, 1.0f, SoundCue.WOBBLE),
    GLOBE("雪景球", "轻捏或摇一摇，让小屋下雪", 0.055f, 0.048f, 1.08f, SoundCue.ICE_CRACK),
    BIRD("发条鸟", "轻捏上弦，它会拍翅跳舞", 0.042f, 0.051f, 1.08f, SoundCue.GROW),
    MUSIC_BOX("雨伞八音盒", "轻捏发条，听它唱一小段", 0.054f, 0.053f, 1f, SoundCue.BELL),
    ROCKER("小木马", "轻捏摇一摇，试试左右推", .048f,.055f,1.05f,SoundCue.KNOCK),
    TOP("彩木陀螺", "拨动木柄，让陀螺转起来", .048f,.044f,1.11f,SoundCue.WOBBLE),
    PRISM("小棱镜", "和亮着的提灯摆在一起", .047f,.051f,1.06f,SoundCue.BELL),
    WHEEL("小齿轮", "向左或右一拨，看它转多久", 0.056f, 0.056f, 0.93f, SoundCue.WOBBLE),
}

internal data class ToySeat(
    val era: Era,
    val toy: Toy,
    val x: Float,
    val hanging: Boolean = false,
    val z: Float = StageGeometry.TRAY_Z,
    val bowl: Site? = null,
    val window: Boolean = false,
)
internal data class ToyPose(val centre: Vector3, val scale: Float, val pitch: Float, val yaw: Float)

/** One-hand toy behaviour, independent of the scene, world, and frame rate. */
internal class ToyMotion(val kind: Toy) {
    var lit = false
        private set
    var angle = 0f
        private set
    var speed = 0f
        private set
    var tilt = 0f
        private set
    var energy = 0f
        private set
    var rainwater = false
        private set
    var yaw = 0f
        private set
    private var tiltVelocity = 0f
    private var distance = 0f
    private var cooldown = 0f
    private var direction = 0

    val spunByHand get() = kind == Toy.WHEEL || kind == Toy.PINWHEEL || kind == Toy.TOP
    // When the spinning top loses speed it precesses a little, then settles in the cup.
    val lean: Float get() {
        val x = (abs(speed)/600f).coerceIn(0f,1f)
        return 12f*4f*x*(1f-x)+2f*x
    }

    fun tap(): SoundCue {
        energy = 1f
        when (kind) {
            Toy.BELL -> { tiltVelocity = 510f; cooldown = 0.20f }
            Toy.CUP -> tiltVelocity = -320f
            Toy.LAMP -> { lit = !lit; tiltVelocity = 106f }
            Toy.GLOBE -> tiltVelocity = 225f
            Toy.BIRD -> tiltVelocity = -138f
            Toy.ROCKER -> tiltVelocity = if (tilt>0f) -232f else 232f
            Toy.TOP -> speed = if (speed<0f) -1180f else 1180f
            Toy.PRISM -> yaw = if (yaw>=0f) -32f else 32f
            Toy.MUSIC_BOX -> speed = 205f
            Toy.WHEEL, Toy.PINWHEEL -> speed = if (speed < 0f) -880f else 880f
        }
        return kind.sound
    }

    fun catchRain() {
        if (kind != Toy.CUP) return
        rainwater = true
        tiltVelocity = 150f
        energy = 1f
    }

    fun start() {
        distance = 0f
        direction = 0
    }

    /** A bell needs a stroke, not a noisy pointer event. Spin direction follows the hand. */
    fun pull(delta: Vector3, seconds: Float): SoundCue? {
        val dt = seconds.coerceIn(0.009f, 0.13f)
        val vx = (delta.x / dt).coerceIn(-3f, 3f)
        val vy = (delta.y / dt).coerceIn(-3f, 3f)
        val vz = (delta.z / dt).coerceIn(-3f, 3f)
        if (kind==Toy.ROCKER) {
            tiltVelocity = (tiltVelocity-vx*48f).coerceIn(-230f,230f)
            if (cooldown<=0f && abs(delta.x)>.012f && abs(vx)>.36f) {
                cooldown=.38f
                return kind.sound
            }
            return null
        }
        if (spunByHand) {
            if (abs(vx) > 0.06f) speed = (0.4f * speed + vx * 510f).coerceIn(-1230f, 1230f)
            return null
        }
        val strong = if (abs(vx) > abs(vy)) vx else vy
        val dir = if (strong >= 0f) 1 else -1
        if (dir != direction) distance = 0f
        direction = dir
        distance += abs(strong * dt)
        tiltVelocity = (tiltVelocity + (vx * 2200f + vz * 1200f) * dt).coerceIn(-450f, 450f)
        yaw = (yaw + delta.x * 200f + delta.z * 380f).coerceIn(-68f, 68f)
        if (cooldown <= 0f && abs(strong) > 0.25f && distance > 0.046f) {
            cooldown = 0.245f
            energy = 1f
            distance = 0f
            if (kind == Toy.GLOBE || kind == Toy.BIRD) return kind.sound
            if (kind == Toy.BELL) {
                tiltVelocity = dir * 460f
                return SoundCue.BELL
            }
        }
        return null
    }

    fun advance(seconds: Float, held: Boolean, warm: Boolean = false) {
        var time = seconds.coerceIn(0f, 0.1f)
        while (time > 0f) {
            val dt = minOf(1f / 100f, time)
            time -= dt
            angle = (angle + speed * dt) % 360f
            val friction = when (kind) {
                Toy.MUSIC_BOX -> .50f
                Toy.TOP -> .61f
                else -> .86f
            }
            speed *= exp(-friction * dt)
            if (abs(speed) < 2f) speed = 0f
            if (kind==Toy.ROCKER) {
                tiltVelocity -= (tilt*133f+tiltVelocity*3.05f)*dt
                tilt = (tilt + tiltVelocity*dt).coerceIn(-14f,14f)
            } else {
                tiltVelocity -= (tilt * 196f + tiltVelocity * 6.4f) * dt
                tilt = (tilt + tiltVelocity * dt).coerceIn(-35f, 35f)
            }
            if (!held) yaw *= exp(-dt * 5f)
            val decay = when (kind) {
                Toy.GLOBE, Toy.MUSIC_BOX -> 0.295f
                Toy.BIRD -> 0.44f
                else -> 0.63f
            }
            energy = if (warm) 1f else (energy - dt * decay).coerceAtLeast(0f)
            cooldown = (cooldown - dt).coerceAtLeast(0f)
        }
    }
}
