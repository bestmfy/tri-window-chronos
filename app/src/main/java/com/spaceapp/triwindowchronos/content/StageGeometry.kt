package com.spaceapp.triwindowchronos.content

import com.pico.spatial.core.math.Vector3
import com.spaceapp.triwindowchronos.*
import com.spaceapp.triwindowchronos.Era.*
import com.spaceapp.triwindowchronos.RelayLevel.*
import com.spaceapp.triwindowchronos.Site.*
import kotlin.math.*

internal data class StageEnvelope(val halfX: Float, val halfY: Float, val halfZ: Float)

internal data class EraAnimState(
    var x: Float,
    var y: Float,
    var z: Float,
    var yaw: Float,
    var scale: Float,
)


/** Metres, +Z towards the viewer. Contact points, trigger centres and renderer share this frame. */
internal object StageGeometry {
    // The four original playsets share this single metre conversion. A full roof spans 33 cm.
    const val UNIT = .080f
    fun pt(x:Float,y:Float,z:Float) = Vector3(UNIT*x,UNIT*y,UNIT*z)
    const val FLOOR_Y = 1.572f*UNIT
    const val LANE = 1.09f*UNIT
    const val TABLE_PITCH = 11f
    const val TRAY_Y = .52f*UNIT
    const val TRAY_Z = 2.018f*UNIT
    const val FRONT_LANE = 1.101f*UNIT
    const val ROBOT_SCALE = UNIT*.831f/.0772f
    const val GRID = .917f*UNIT
    const val AXIS_HEIGHT = 3.716f*UNIT
    const val LIFT_TRAVEL = .484f*UNIT
    const val ROOF_Y = 5.31f*UNIT
    const val ROOF_Z = .016f
    val ROOF_SIZE = Vector3(.169f,.040f,.100f)
    fun seatSize(site: Site): Vector3 = when {
        site == VAULT -> Vector3(.140f,.108f,.105f)
        site.socket in 0..8 -> Vector3(.056f,.050f,.029f)
        site == WELL || site == DRAIN -> Vector3(.066f,.056f,.062f)
        site == BASKET || site == FIRE || site == LOAD -> Vector3(.076f,.062f,.065f)
        else -> Vector3(.048f,.048f,.039f)
    }
    private val cp = cos(TABLE_PITCH * PI.toFloat() / 180f)
    private val sp = sin(TABLE_PITCH * PI.toFloat() / 180f)
    val VAULT_POS = Vector3(-.374f,-.300f,.223f)
    private val WING_VAULT = Vector3(-.487f,-.323f,.192f)
    fun vaultPos(level: RelayLevel) = if (level == HUB) WING_VAULT else VAULT_POS
    fun vaultItemPos(level: RelayLevel) = vaultPos(level).let { Vector3(it.x,it.y+.077f,it.z) }
    fun ramp(t: Float): Float = t.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
    fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
    fun lerp(a: Vector3, b: Vector3, t: Float) =
        Vector3(mix(a.x, b.x, t), mix(a.y, b.y, t), mix(a.z, b.z, t))
    fun between(v: Long, a: Long, b: Long) = ((v-a).toFloat()/(b-a)).coerceIn(0f, 1f)
    fun screenDist(p: Vector3, q: Vector3) = hypot(p.x-q.x, p.y-q.y)
    fun dist(a: Vector3, b: Vector3) = hypot(screenDist(a,b), a.z-b.z)
    fun isQuickTap(distance: Float, ms: Long) = distance < .008f || (ms < 245 && distance < .014f)

    /** A legal green snap wins over short tap heuristics, including on a reduced side rack. */
    fun quickRelease(distance:Float,ms:Long,snap:Boolean) = !snap && isQuickTap(distance,ms)
    fun canFlick(id:Piece?,distance:Float) = id?.switch == true && distance < .109f

    // The two storeys need more headroom. Only their fireworks span the full width.
    data class VolumeDp(val width:Int,val height:Int,val depth:Int) {
        val viewportDepth get() = depth-40
    }
    val rowVolume = VolumeDp(2400,1640,1360)
    val towerVolume = VolumeDp(2700,2640,1520)

    fun stageScale(level:RelayLevel, zoom:Float, size:Float, widthDp:Float, heightDp:Float,
                   metresPerDp:Float):Float {
        fun limit(l:RelayLevel, focus:Float, width:Float, height:Float, depth:Int):Float {
            val env = displayEnvelope(focus,l)
            val half = metresPerDp * .5f
            return minOf(
                width * half * (if (l==HUB) .98f else .92f) / env.halfX,
                height * half * clearForHud(l,focus) / env.halfY,
                depth * half * .90f / env.halfZ,
                1.65f,
            ).coerceAtLeast(.28f)
        }
        val volume = if (level==HUB) towerVolume else rowVolume
        val safe = limit(level,zoom,widthDp,heightDp,volume.viewportDepth)
        // Keep the tower's local joints, path and grabs in one frame. Compensate once at the root.
        val target = if (level!=HUB) safe else limit(ORCHARD,1f,rowVolume.width.toFloat(),
            rowVolume.height.toFloat(),rowVolume.viewportDepth) / ClockhousePath.SCALE
        return (target * (size/1.18f)).coerceIn(.28f,safe)
    }

    /** Safe for the full zoom sweep, the two toy stands and the highest point of the celebration. */
    fun clearForHud(level:RelayLevel,zoom:Float):Float = when {
        level==HUB -> .778f
        zoom>1.01f -> .73f
        else -> .793f
    }

    fun computeStageEnvelope(focusScale: Float, level: RelayLevel = ORCHARD): StageEnvelope {
        val k = focusScale.coerceIn(1f,1.52f)-1f
        return if (level == HUB) StageEnvelope(.651f,.522f,.357f)
        else StageEnvelope(.576f+k*.092f,.366f+k*.294f,.36f)
    }

    // Allow the salutes to reach the sides without changing any prop's drag limits.
    fun displayEnvelope(focusScale: Float, level: RelayLevel): StageEnvelope {
        val play = computeStageEnvelope(focusScale,level)
        return if (level == HUB) play.copy(halfX = .735f) else play
    }

    /** Bounds are measured in the owner's frame, including any previous uniform scale.
     * The design envelope also reserves the positions of initially hidden, movable parts. */
    fun fitScale(wanted:Float, current:Float, envelope:StageEnvelope, low:Vector3, high:Vector3):Float {
        fun limit(negative:Float,positive:Float,half:Float):Float {
            val radius = max(abs(negative),abs(positive))
            return if (!radius.isFinite() || radius<=0f) wanted else wanted*half*current/radius
        }
        return minOf(wanted,limit(low.x,high.x,envelope.halfX),
            limit(low.y,high.y,envelope.halfY),limit(low.z,high.z,envelope.halfZ))
    }

    fun computeTargetAnim(day: Era, active: Era, zoom: Float, level: RelayLevel = ORCHARD): EraAnimState {
        if (level == HUB) return ClockhousePath.room(day)
        val focus = zoom.coerceIn(1f,1.52f)
        val other = 1f-(focus-1f)*.30f
        val width = 4.166f*UNIT
        val aisle = .260f*UNIT
        val full = width*(focus+other*2)+aisle*2
        val k = if (day == active) focus else other
        val prior = day.ordinal*(width*other+aisle)+if (day.ordinal>active.ordinal) width*(focus-other) else 0f
        // Keep the walking lane on the same horizontal plane when the player looks at an enlarged room.
        return EraAnimState(-full/2+prior+k*width/2, -.151f-(k-1f)*(FLOOR_Y*cp-LANE*sp),
            -.099f-(k-1f)*(FLOOR_Y*sp+LANE*cp),0f,k)
    }

    fun localToStage(a: EraAnimState, local: Vector3): Vector3 {
        val rad = a.yaw * (PI.toFloat() / 180f)
        val c = cos(rad)
        val s = sin(rad)
        val y = local.y * cp - local.z * sp
        val z = local.y * sp + local.z * cp
        return Vector3(a.x + (local.x * c + z * s) * a.scale, a.y + y * a.scale,
            a.z + (-local.x * s + z * c) * a.scale)
    }

    fun stageToLocal(a: EraAnimState, stage: Vector3): Vector3 {
        val dx = (stage.x - a.x) / a.scale.coerceAtLeast(0.1f)
        val dy = (stage.y - a.y) / a.scale.coerceAtLeast(0.1f)
        val dz = (stage.z - a.z) / a.scale.coerceAtLeast(0.1f)
        val rad = -a.yaw * (PI.toFloat() / 180f)
        val c = cos(rad)
        val s = sin(rad)
        val z = -dx * s + dz * c
        return Vector3(dx * c + dz * s, dy * cp + z * sp, -dy * sp + z * cp)
    }

    fun dragProp(origin: Vector3, delta: Vector3, level: RelayLevel, zoom: Float): Vector3 {
        val env = computeStageEnvelope(zoom, level)
        return Vector3((origin.x + delta.x).coerceIn(-env.halfX + 0.052f, env.halfX - 0.052f),
            (origin.y + delta.y).coerceIn(-env.halfY + 0.022f, env.halfY - 0.085f),
            (origin.z + delta.z).coerceIn(-0.222f, 0.310f))
    }


    // A flat ray on a distant controller has little or no depth travel. Deliberate 3D
    // movement also tests depth, so carrying a part right past the mouth won't catch it.
    fun touchesDepth(from: Vector3, hand: Vector3, to: Vector3, radius: Float) =
        abs(from.z-hand.z) < .036f || abs(hand.z-to.z) <= maxOf(.075f, radius*1.37f)
    /** Pots, baskets and drip trays can be closer than an eye-friendly magnet radius.
     * Avoid offering a second target through a resting object. For neighbours the
     * release must be closer to the destination than to the starting grip. */
    fun approaches(from:Vector3, hand:Vector3, to:Vector3, radius:Float):Boolean {
        val remaining = screenDist(hand,to)
        if (remaining>radius) return false
        if (screenDist(from,to)<=radius*1.20f && remaining>=screenDist(hand,from)) return false
        return touchesDepth(from,hand,to,radius)
    }

    /** The pot, not the tiny receiving saucer, is the reference for a pull.
     * The root must clear the rim. A stationary pinch is handled separately.
     * Keep the vault out of this gesture: plants cannot travel through it. */
    fun uprooted(from: Vector3, hand: Vector3, room: EraAnimState, level: RelayLevel): Boolean =
        !isVaultDrop(hand, level) && dist(from,hand) >= .029f * room.scale

    fun isVaultDrop(stagePos: Vector3, level: RelayLevel = ORCHARD): Boolean {
        val v = vaultPos(level)
        return abs(stagePos.x-v.x)<.084f && stagePos.y-v.y in -.030f.. .114f
    }

    fun vaultDestination(stage: Vector3, rooms: Map<Era, EraAnimState>): Era? =
        rooms.entries.minByOrNull { (_, a) ->
            val dx = (stage.x-a.x)/a.scale
            val dy = (stage.y-a.y)/a.scale-.187f
            dx*dx+dy*dy
        }?.takeIf { (_, a) ->
            abs(stage.x-a.x) <= a.scale*.178f && (stage.y-a.y)/a.scale in -.056f.. .475f
        }?.key

    const val GALLERY_BASE = -0.187f
    const val GALLERY_Z = -0.055f
    const val GALLERY_CENTER = GALLERY_BASE + 0.236f
    val CLOCK_GRIP = Vector3(0.067f, 0.075f, 0.067f)
    fun swingAngle(angle: Float, dx: Float): Float =
        (angle + dx * 57.29578f / ClockhousePath.PENDULUM_ARM)
            .coerceIn(-ClockhousePath.MAX_ANGLE, ClockhousePath.MAX_ANGLE)

    val CORE_HIT_SIZE = Vector3(0.082f, 0.085f, 0.074f)

    fun gallerySlot(level: RelayLevel): Vector3 {
        require(level.isMainRoom)
        val left = level == ORCHARD || level == LIGHT
        val bottom = level == ORCHARD || level == SNOW
        return Vector3(if (left) -0.162f else 0.162f,
            GALLERY_BASE + if (bottom) 0.022f else 0.242f, GALLERY_Z + 0.004f)
    }

    fun galleryTray(level: RelayLevel): Vector3 {
        require(level.isMainRoom)
        val x = (level.number - 2.5f) * 0.230f
        return Vector3(x,-.296f,if (abs(x)>.20f) .137f else .152f)
    }

    fun dragMiniature(pos: Vector3, delta: Vector3, scale: Float): Vector3 {
        val gain = 1.40f / scale.coerceAtLeast(0.30f)
        return Vector3((pos.x + delta.x * gain).coerceIn(-0.464f, 0.464f),
            (pos.y + delta.y * gain).coerceIn(-0.335f, 0.249f),
            (pos.z + delta.z * gain).coerceIn(-0.25f, 0.275f))
    }

    // The ray can remain at tray depth throughout a drag. Only the visible slot matters.
    fun fitsGallerySlot(piece: Vector3, slot: Vector3): Boolean {
        val x = (piece.x - slot.x) / 0.145f
        val y = (piece.y - slot.y) / 0.105f
        return x * x + y * y <= 1f
    }


    fun toyHitSize(toy: Toy):Vector3 {
        val width = maxOf(toy.width + .006f,.039f)
        return Vector3(width,maxOf(.035f,toy.height+.005f),minOf(width,.046f))
    }

    fun toys(level: RelayLevel, day: Era): List<ToySeat> {
        if (level == HUB) return emptyList()
        val main = when (level) {
            ORCHARD -> listOf(Toy.PINWHEEL, Toy.CUP, Toy.BIRD)
            SNOW -> listOf(Toy.CUP, Toy.MUSIC_BOX, Toy.GLOBE)
            GEAR -> listOf(Toy.CUP, Toy.WHEEL, Toy.TOP)
            else -> listOf(Toy.PINWHEEL, Toy.BIRD, Toy.PRISM)
        }[day.ordinal]
        val seat = ToySeat(day,main,-1.522f*UNIT)
        if (level == ORCHARD && day == PAST) return listOf(seat,ToySeat(day,Toy.ROCKER,1.498f*UNIT))
        val small = if (day == PRESENT) Toy.LAMP else Toy.BELL
        return listOf(seat,ToySeat(day,small,1.519f*UNIT,hanging=level != GEAR))
    }

    const val HOOK_Y = 1.344f*UNIT
    const val HOOK_Z = 2.009f*UNIT

    /** The toy's handle stays attached while it swings. Offsets are in the toy's own units. */
    fun swingOffset(kind: Toy, degrees: Float): Vector3 {
        val r = kind.height * 0.5f
        val theta = degrees * PI.toFloat() / 180f
        return Vector3(r * sin(theta), r * (1f - cos(theta)), 0f)
    }

    // The two rockers are circular arcs. Roll the centre by the arc length without sliding.
    private const val ROCK_RADIUS = .632f*UNIT
    fun rockerPivot(angle:Float) = Vector3(-ROCK_RADIUS*angle*(PI.toFloat()/180f),
        ROCK_RADIUS-Toy.ROCKER.height/2,0f)

    // A small fan of coloured light stays inside the two-peg play stand.
    fun spectrumPoint(peg:Int, band:Int):Vector3 {
        val direction = if (peg==0) -1f else 1f
        val theta = (26f+band*9f)*PI.toFloat()/180f
        return Vector3(pegX(peg)+direction*.073f*cos(theta),
            SHELF_Y+.045f+.073f*sin(theta),SHELF_Z+.020f)
    }

    const val SHELF_Y = -0.304f
    const val SHELF_Z = 0.234f
    const val SHELF_X = 0.388f
    private const val PEG = 0.073f
    fun pegX(i: Int) = SHELF_X + if (i == 0) -PEG else PEG
    private val sideTable = Vector3(SHELF_X,SHELF_Y,SHELF_Z)
    private val wingTable = Vector3(.505f,-.438f,.193f)
    fun trayOrigin(level: RelayLevel) = if (level == HUB) wingTable else sideTable
    fun trayScale(level: RelayLevel) = if (level == HUB) .84f else 1f
    fun trayItemScale(level: RelayLevel) = 1.28f * trayScale(level)
    fun trayHitSize(level: RelayLevel) = trayScale(level).let { Vector3(.131f*it,.084f*it,.124f*it) }
    fun trayCentre(i: Int, level: RelayLevel = ORCHARD): Vector3 {
        val p = trayOrigin(level)
        val k = trayScale(level)
        return Vector3(p.x + (pegX(i)-SHELF_X)*k,p.y+.035f*k,p.z)
    }
    fun trayPoint(i: Int, id: Piece, level: RelayLevel = ORCHARD): Vector3 {
        val height = when (id) {
            Piece.SEED -> .277f * UNIT
            Piece.APPLE -> .259f * UNIT
            Piece.JUG -> .333f * UNIT
            Piece.COG -> .345f * UNIT
            else -> .023f
        }
        val p = trayCentre(i,level)
        return Vector3(p.x,trayOrigin(level).y + height*trayItemScale(level),p.z)
    }

    /** A ray may have zero depth travel. The shelf is below the room handles.
     * A tiny movement of an already parked grip must remain a pinch. */
    fun trayTarget(hand: Vector3, from: Vector3, current: Int? = null, level: RelayLevel = ORCHARD): Int? {
        val origin = trayOrigin(level)
        val k = trayScale(level)
        if (abs(hand.x-origin.x) > .153f*k || (hand.y-origin.y)/k !in -.033f.. .113f) return null
        val i = if (hand.x < origin.x) 0 else 1
        if (current == i && dist(from,hand) < .017f) return null
        return i.takeIf { touchesDepth(from,hand,trayCentre(i,level),.098f) }
    }

    fun displayScale(toy: Toy) = toy.scale * 1.93f
    fun displayPose(toy: Toy, i: Int): ToyPose {
        val scale = displayScale(toy)
        return ToyPose(Vector3(pegX(i), SHELF_Y + toy.height * scale * 0.5f, SHELF_Z), scale, 0f, 0f)
    }

    fun roomToyPosition(seat: Toy) = TRAY_Y + seat.height * seat.scale * 0.5f
    fun seatPose(seat: ToySeat, room: EraAnimState): ToyPose {
        if (seat.window) {
            val scale = minOf(seat.toy.scale,.035f / seat.toy.width)
            val p = Vector3(seat.x,windowY + seat.toy.height*scale*.5f,windowZ)
            return ToyPose(localToStage(room,p),room.scale*scale,TABLE_PITCH,room.yaw)
        }
        val local = if (seat.hanging)
            Vector3(seat.x, HOOK_Y - seat.toy.height * seat.toy.scale * 0.5f, HOOK_Z)
        else Vector3(seat.x, roomToyPosition(seat.toy), seat.z)
        return ToyPose(localToStage(room, local), room.scale * seat.toy.scale, TABLE_PITCH, room.yaw)
    }

    /** The front rail is continuous in x. Keep the hand's x unless a neighbour,
     * the well or a handle needs that space. Reserved home positions allow an
     * occupied display to send a toy back without pushing it through another toy. */
    const val RAIL_WIDTH = .304f
    const val windowY = .174f
    const val windowZ = .018f
    const val windowX = .014f
    private fun clearance(toy: Toy) = toyHitSize(toy).x*toy.scale*.5f + .002f

    fun ledge(level: RelayLevel, home: ToySeat, day: Era, room: EraAnimState, hand: Vector3,
              occupied: List<ToySeat>): ToySeat? {
        val radius = clearance(home.toy)
        val limit = RAIL_WIDTH/2 - radius
        val x = stageToLocal(room,hand).x.coerceIn(-limit,limit)
        val avoid = (occupied + toys(level,day).filter { it != home })
            .filter { it.era==day && it.bowl==null && !it.window }
            .map { it.x to (radius+clearance(it.toy)) }
            .toMutableList()
        if (level==SNOW) avoid += 0f to (.077f+radius)
        val candidates = mutableListOf(x,-limit,limit)
        for ((p,r) in avoid) {
            candidates += p-r
            candidates += p+r
        }
        val best = candidates.filter { test ->
            abs(test) <= limit && avoid.none { (p,r) -> abs(test-p)+.00001f < r }
        }.minByOrNull { abs(it-x) } ?: return null
        return ToySeat(day,home.toy,best)
    }

    /** Actual hanging baskets can hold a small toy. They cannot bear two
     * objects at once. A puzzle weight replaces the lighter toy. */
    fun bowlFree(w: RelayWorld, day: Era, site: Site): Boolean = when (site) {
        BASKET -> w.level==ORCHARD && w[day].fruit.site!=BASKET
        LOAD -> w.level==GEAR && day==PRESENT && w[day].jug.site!=LOAD
        else -> false
    }

    fun toyRest(w: RelayWorld, home: ToySeat, day: Era, room: EraAnimState, hand: Vector3,
                occupied: List<ToySeat>): ToySeat? {
        val bowl = mechanismAt(w,day,room,hand)
        if (bowl != null && bowlFree(w,day,bowl) && occupied.none { it.era==day && it.bowl==bowl }) {
            val point = point(w,day,bowl)
            return ToySeat(day,home.toy,point.x,z=point.z,bowl=bowl)
        }
        if (home.hanging && day==home.era && screenDist(hand,seatPose(home,room).centre)<.036f*room.scale)
            return home
        // In the snow study the centre of the lower ledge is a working drain.
        // There is a second actual sill between the flower pot and the jug.
        val lower = ledge(w.level,home,day,room,hand,occupied)
        if (w.level==SNOW && occupied.none { it.era==day && it.window }) {
            val local = stageToLocal(room,hand)
            if (lower==null || abs(local.x)<.082f || local.y>.123f) {
                return ToySeat(day,home.toy,local.x.coerceIn(.008f,.020f),z=windowZ,window=true)
            }
        }
        return lower
    }

    fun restingPose(w: RelayWorld, seat: ToySeat, room: EraAnimState): ToyPose {
        val bowl = seat.bowl ?: return seatPose(seat,room)
        val p = point(w,seat.era,bowl)
        val scale = minOf(seat.toy.scale,.038f / seat.toy.width)
        val bottom = p.y - if (bowl==BASKET) .023f else .026f
        val local = Vector3(p.x,bottom+seat.toy.height*scale*.5f,p.z)
        return ToyPose(localToStage(room,local),room.scale*scale,TABLE_PITCH,room.yaw)
    }

    /** The occupied peg can be replaced explicitly. A loose toss uses a free peg first. */
    fun shelfSlot(p: Vector3, first: Boolean, second: Boolean): Int {
        if (abs(p.x - SHELF_X) < 0.156f && abs(p.y - SHELF_Y) < 0.116f)
            return if (p.x < SHELF_X) 0 else 1
        return when {
            !first -> 0
            !second -> 1
            p.x < SHELF_X -> 0
            else -> 1
        }
    }

    fun handPoint(a: Vector3, d: Vector3, envelope: StageEnvelope): Vector3 {
        val hx = envelope.halfX - 0.075f
        return Vector3((a.x + d.x).coerceIn(-hx, hx),
            (a.y + d.y).coerceIn(SHELF_Y, minOf(0.240f, envelope.halfY - 0.075f)),
            (a.z + d.z).coerceIn(-0.17f, 0.288f))
    }

    /** Follow the hand in depth. A screen-plane pinch also lifts the object clear of furniture. */
    fun handPose(kind: Toy, start: ToyPose, p: Vector3, pull: Float = 0f): ToyPose {
        val lift = ramp(max(dist(start.centre, p), pull) / 0.105f)
        // Tall toys on the enlarged tray already reach z=0.289. Keep a small lift
        // available there while leaving clearance for the front of the display model.
        val centre = Vector3(p.x, p.y, p.z + (0.309f - p.z).coerceIn(0f, 0.067f) * lift)
        return ToyPose(centre, start.scale + (displayScale(kind) - start.scale) * lift,
            start.pitch * (1f - lift), start.yaw * (1f - lift))
    }

    /** Arcing toss with one impact and two decreasing rebounds. The item never falls below its support. */
    fun tossPose(start: ToyPose, target: ToyPose, fraction: Float, toHook: Boolean = false): ToyPose {
        val t = fraction.coerceIn(0f, 1f)
        if (t == 1f) return target
        val along = if (toHook) t else (t / 0.66f).coerceAtMost(1f)
        val ease = ramp(along)
        // Come in from the front under the eaves. A vertical bounce would clip through the roof.
        val forward = if (toHook) 0.050f * sin(t * PI.toFloat()) else 0f
        val bounce = when {
            toHook -> 0f
            t <= 0.66f -> 0.056f * 4f * along * (1f - along)
            t < 0.88f -> 0.018f * sin((t - 0.66f) * PI.toFloat() / 0.22f)
            else -> 0.005f * sin((t - 0.88f) * PI.toFloat() / 0.12f)
        }
        fun mix(a: Float, b: Float) = a + (b - a) * ease
        val a = start.centre
        val b = target.centre
        return ToyPose(Vector3(mix(a.x, b.x), mix(a.y, b.y) + bounce, mix(a.z, b.z) + forward),
            mix(start.scale, target.scale), mix(start.pitch, target.pitch), mix(start.yaw, target.yaw))
    }

    // A deliberate pull out of the room also detaches a toy without a lateral flick.
    private const val TOY_LIFT_DISTANCE = 0.086f
    fun toyTouchesVault(hand: Vector3, pull: Float, level: RelayLevel): Boolean =
        pull <= TOY_LIFT_DISTANCE && isVaultDrop(hand, level)

    fun toyDestination(hand: Vector3, rooms: Map<Era, EraAnimState>, pull: Float): Era? =
        if (pull > TOY_LIFT_DISTANCE) null else vaultDestination(hand, rooms)


    /** A lateral carry into another house wins over incidental controller depth.
     * Pulling straight out in front of the original toy still picks a free display. */
    fun toyDropRoom(hand: Vector3, rooms: Map<Era,EraAnimState>, pull: Float, start: Vector3): Era? {
        if (trayTarget(hand,start)!=null) return null
        return if (screenDist(hand,start) > .082f) vaultDestination(hand,rooms)
            else toyDestination(hand,rooms,pull)
    }

    fun mechanismAt(w: RelayWorld, day: Era, room: EraAnimState, hand: Vector3): Site? =
        listOf(BASKET, LOAD, POT, WELL, AXLE).filter { slot ->
            SeasonMechanisms.controls(w.level,day).any { slot in SeasonMechanisms.sites(w.level, day, it) }
        }.firstOrNull { slot ->
            screenDist(hand, localToStage(room, point(w, day, slot))) < .048f * room.scale
        }

    fun lane(level: RelayLevel) = if (level == GEAR) FRONT_LANE else LANE
    fun entry(level: RelayLevel, day: Era) =
        if (level == GEAR) 1.057f*UNIT+day.ordinal*LIFT_TRAVEL else FLOOR_Y
    fun exit(level: RelayLevel, day: Era) = entry(level,day.next ?: PAST)

    fun rack(x:Float,y:Float) = pt((x-1f)*.917f,4.134f-y*.706f,.265f+y*.167f)
    fun rack(point: Point) = rack(when (point.x) { -1 -> -.612f; 3 -> 2.612f; else -> point.x.toFloat() },
        when (point.y) { -1 -> -.51f; 3 -> 2.51f; else -> point.y.toFloat() })

    fun switchPoint(day:Era,id:Piece,level:RelayLevel):Vector3 = when (id) {
        Piece.TROUGH -> if (level==HUB) pt(-.725f,4.08f,.159f) else pt(0f,4.05f,-.041f)
        Piece.BOARD -> pt(0f,.902f,1.26f)
        Piece.WHEEL -> pt(-1.034f,3.716f,.627f)
        Piece.BRAKE -> pt(.782f,3.074f,.792f)
        else -> error("No handle for $day $id")
    }

    fun shutterTravel(w:RelayWorld, day:Era):Float = when {
        w[day].fruit.site != BASKET -> 0f
        day != PAST && w.grown -> .228f
        else -> 1.135f
    }
    fun counterStroke(w:RelayWorld):Float {
        val r = w[PRESENT]
        if (r.jug.site != LOAD || !r.jug.wet) return 0f
        if (!w.loaded(r) || w.finale && w.grown) return .08f
        if (w.robotEra == FUTURE || w.won) return 1f
        if (w.robotEra == PAST) return .18f
        if (w.finale) return .18f + .82f*ramp(between(w.robotWalkMs,Clockhouse.BOARD_LIFT_MS,Clockhouse.LIFT_TOP_MS))
        // The loaded basket first drops to the catch while the car remains flush
        // with the entry. The second stroke is coupled to the travelling platform.
        val taut = ramp(between(w.robotWalkMs, 0, Clockhouse.TENSION_END))
        return .18f + .25f*taut + .57f*CabinPath.progress(w,PRESENT)
    }
    fun millAngle(w: RelayWorld, day: Era):Float =
        if (w.finale) counterStroke(w)*297f
        else if (day==PRESENT && w.loaded(w[PRESENT])) counterStroke(w)*304f
        else (CabinPath.lift(w,day)-entry(GEAR,day))*304f/LIFT_TRAVEL

    // All plumbing and water drops use the same points. The last segment is a free fall
    // directly below the spout, leaving a visible gap above the catch tray.
    val dripTray = pt(-.928f,2.448f,.389f)
    val meltPipe = listOf(pt(1.173f,3.193f,.270f),pt(-.752f,3.006f,.185f),
        pt(-.928f,2.965f,.389f),pt(-.928f,2.745f,.389f))
    fun meltDrop(t:Float):Vector3 {
        val f = t.coerceIn(0f,1f)
        return when {
            f<.56f -> lerp(meltPipe[0],meltPipe[1],f/.56f)
            f<.68f -> lerp(meltPipe[1],meltPipe[2],(f-.56f)/.12f)
            f<.80f -> lerp(meltPipe[2],meltPipe[3],(f-.68f)/.12f)
            else -> {
                val fall = (f-.80f)/.20f
                lerp(meltPipe.last(),dripTray,fall*fall)
            }
        }
    }
    fun loadPoint(w: RelayWorld) = pt(1.202f,3.325f-.609f*counterStroke(w),.450f)
    const val FOLD_ANGLE = -63.7f
    const val FLOAT_BASE = .845f
    const val FLOAT_TRAVEL = .69f
    val boardGrip = pt(-.627f,.086f,.721f)
    val brakeGrip = pt(.191f,-.163f,.041f)
    fun boardPoint(w:RelayWorld,d:Era):Vector3 {
        val angle = if (w[d].folded) FOLD_ANGLE * PI.toFloat()/180f else 0f
        val height = FLOAT_BASE + if (w[d].water) FLOAT_TRAVEL else 0f
        return Vector3(boardGrip.x,height*UNIT+boardGrip.y*cos(angle)-boardGrip.z*sin(angle),
            .642f*UNIT+boardGrip.y*sin(angle)+boardGrip.z*cos(angle))
    }

    /** Visual centres from the authored scene. Only the board has a hinged, moving input. */
    fun point(w:RelayWorld,day:Era,site:Site):Vector3 {
        val final = w.finale
        return when(site) {
            GOLD_REST -> pt(-1.543f,3.402f,.410f)
            BLUE_REST -> pt(1.543f,3.402f,.410f)
            POT -> pt(-1.233f,2.913f,.072f)
            DISH -> pt(-.680f,2.530f,.065f)
            TREE -> when {
                final -> pt(-1.278f,1.376f,2.115f)
                w.level == ORCHARD -> pt(-.864f,3.696f,.684f)
                else -> pt(-.818f,3.288f,.445f)
            }
            BASKET -> pt(.984f,4.039f-shutterTravel(w,day),1.018f)
            SHELF -> when {
                final && day==FUTURE -> pt(1.520f,.827f,2.0f)
                w.level==SNOW -> pt(-.512f,2.369f,.119f)
                else -> pt(1.382f,2.822f,-.337f)
            }
            DRAIN -> if (final) stageToLocal(ClockhousePath.room(day),ClockhousePath.drain)
                else pt(0f,.808f,1.820f)
            STAND -> when {
                final && day==FUTURE -> pt(.695f,.908f,1.834f)
                final -> pt(-.702f,2.650f,.082f)
                w.level==GEAR -> pt(-1.183f,2.650f,.082f)
                else -> pt(1.084f,2.497f,-.015f)
            }
            LOAD -> loadPoint(w)
            DRIP -> dripTray
            WELL -> if (final) stageToLocal(ClockhousePath.room(day),ClockhousePath.well)
                else pt(.564f,1.405f,1.733f)
            RACK -> when {
                final && day==FUTURE -> pt(-.367f,.967f,1.851f)
                // The mill's loose gear rests on the continuous floor behind the walk to the lift.
                final && day==PRESENT -> Vector3(.61f*UNIT,FLOOR_Y+.345f*UNIT,.57f*UNIT)
                final -> pt(1.088f,2.332f,1.106f)
                else -> pt(1.088f,4.434f,.861f)
            }
            FIRE -> pt(1.173f,3.621f,.270f)
            AXLE -> pt(-.349f,3.716f,.64f)
            else -> {
                require(site.socket in 0..8)
                rack((site.socket%3).toFloat(),(site.socket/3).toFloat())
            }
        }
    }

    fun origin(w:RelayWorld,day:Era,id:Piece):Vector3 = when {
        id==Piece.BOARD -> boardPoint(w,day)
        id.switch -> switchPoint(day,id,w.level)
        else -> point(w,day,w.item(id,day).site)
    }
    fun snapRadius(id:Piece,site:Site) = when {
        id.mirror -> .042f
        id==Piece.SEED -> .040f
        site==WELL || site==DRAIN -> .058f
        site==DRIP -> .041f
        else -> .056f
    }
    fun hitSize(id:Piece):Vector3 = when (id) {
        Piece.TROUGH -> Vector3(.181f,.041f,.054f)
        Piece.JUG -> Vector3(.091f,.067f,.065f)
        Piece.BRASS,Piece.GLASS -> Vector3(.054f,.052f,.040f)
        Piece.WHEEL -> Vector3(.076f,.092f,.058f)
        Piece.COG -> Vector3(.061f,.062f,.049f)
        Piece.SEED -> Vector3(.069f,.088f,.061f)
        Piece.BOARD -> Vector3(.071f,.040f,.043f)
        else -> Vector3(.052f,.056f,.053f)
    }
}
