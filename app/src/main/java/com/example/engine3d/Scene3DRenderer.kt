package com.example.engine3d

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.example.data.EntityRole
import com.example.data.MotionType
import com.example.data.SceneEntity
import com.example.data.ShapeType
import com.example.data.parseHexToComposeColor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    fun cross(o: Vec3) = Vec3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x,
    )
    fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    fun normalized(): Vec3 {
        val len = sqrt(x * x + y * y + z * z)
        return if (len > 1e-5f) Vec3(x / len, y / len, z / len) else Vec3(0f, 1f, 0f)
    }
}

private data class Face3D(
    val verts: List<Vec3>,
    val fillColor: Color,
    val strokeColor: Color,
    val depth: Float,
    val emissive: Boolean,
)

private val SUN_DIR = Vec3(0.45f, 0.82f, 0.35f).normalized()

data class PlayRuntimeState(
    val playerPos: Vec3 = Vec3(0f, 0.7f, 6.5f),
    val velocityY: Float = 0f,
    val grounded: Boolean = true,
    val score: Int = 0,
    val collectedIds: Set<String> = emptySet(),
    val hitCount: Int = 0,
    val won: Boolean = false,
)

@Composable
fun InteractiveScene3D(
    entities: List<SceneEntity>,
    skyHex: String,
    groundHex: String,
    gridHex: String,
    fogHex: String,
    accentHex: String,
    yawDeg: Float,
    pitchDeg: Float,
    zoom: Float,
    timeSec: Float,
    wireframe: Boolean,
    showGrid: Boolean,
    selectedEntityId: String?,
    playMode: Boolean,
    playState: PlayRuntimeState,
    onCameraDelta: (deltaYaw: Float, deltaPitch: Float, zoomScale: Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val skyColor = parseHexToComposeColor(skyHex, Color(0xFF0B0F17))
    val groundColor = parseHexToComposeColor(groundHex, Color(0xFF141C2B))
    val gridColor = parseHexToComposeColor(gridHex, Color(0xFF22D3EE))
    val fogColor = parseHexToComposeColor(fogHex, Color(0xFF0F172A))
    val accentColor = parseHexToComposeColor(accentHex, Color(0xFFFF6B4A))

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .semantics { contentDescription = "Interactive 3D game scene viewport" }
            .pointerInput(playMode) {
                detectTransformGestures { _, pan, gestureZoom, _ ->
                    onCameraDelta(
                        -pan.x * 0.32f,
                        pan.y * 0.25f,
                        gestureZoom
                    )
                }
            }
    ) {
        drawScene3D(
            entities = entities,
            skyColor = skyColor,
            groundColor = groundColor,
            gridColor = gridColor,
            fogColor = fogColor,
            accentColor = accentColor,
            yawDeg = yawDeg,
            pitchDeg = pitchDeg,
            zoom = zoom,
            timeSec = timeSec,
            wireframe = wireframe,
            showGrid = showGrid,
            selectedEntityId = selectedEntityId,
            playMode = playMode,
            playState = playState,
            drawGizmo = true,
        )
    }
}

@Composable
fun Mini3DPreview(
    entities: List<SceneEntity>,
    skyHex: String,
    gridHex: String,
    fogHex: String,
    accentHex: String,
    modifier: Modifier = Modifier,
    yawDeg: Float = 38f,
) {
    val skyColor = parseHexToComposeColor(skyHex, Color(0xFF0B0F17))
    val gridColor = parseHexToComposeColor(gridHex, Color(0xFF22D3EE))
    val fogColor = parseHexToComposeColor(fogHex, Color(0xFF0F172A))
    val accentColor = parseHexToComposeColor(accentHex, Color(0xFFFF6B4A))

    Canvas(modifier = modifier.fillMaxSize()) {
        drawScene3D(
            entities = entities,
            skyColor = skyColor,
            groundColor = fogColor,
            gridColor = gridColor,
            fogColor = fogColor,
            accentColor = accentColor,
            yawDeg = yawDeg,
            pitchDeg = 28f,
            zoom = 1.05f,
            timeSec = 0f,
            wireframe = false,
            showGrid = true,
            selectedEntityId = null,
            playMode = false,
            playState = PlayRuntimeState(),
            drawGizmo = false,
        )
    }
}

private fun DrawScope.drawScene3D(
    entities: List<SceneEntity>,
    skyColor: Color,
    groundColor: Color,
    gridColor: Color,
    fogColor: Color,
    accentColor: Color,
    yawDeg: Float,
    pitchDeg: Float,
    zoom: Float,
    timeSec: Float,
    wireframe: Boolean,
    showGrid: Boolean,
    selectedEntityId: String?,
    playMode: Boolean,
    playState: PlayRuntimeState,
    drawGizmo: Boolean,
) {
    val w = size.width
    val h = size.height
    if (w < 4f || h < 4f) return

    // Atmospheric sky + horizon glow gradient
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(skyColor, fogColor, groundColor.copy(alpha = 0.92f))
        )
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(accentColor.copy(alpha = 0.16f), Color.Transparent),
            center = Offset(w * 0.5f, h * 0.38f),
            radius = max(w, h) * 0.55f,
        ),
        center = Offset(w * 0.5f, h * 0.38f),
        radius = max(w, h) * 0.55f,
    )

    val yaw = (yawDeg * PI / 180.0).toFloat()
    val pitch = (pitchDeg.coerceIn(8f, 75f) * PI / 180.0).toFloat()
    val dist = (22f / zoom.coerceIn(0.45f, 2.8f))
    val focus = if (playMode) Vec3(playState.playerPos.x * 0.5f, 1.0f, playState.playerPos.z * 0.5f) else Vec3(0f, 0.8f, 0f)
    val camPos = Vec3(
        focus.x + sin(yaw) * cos(pitch) * dist,
        focus.y + sin(pitch) * dist,
        focus.z + cos(yaw) * cos(pitch) * dist,
    )
    val forward = (focus - camPos).normalized()
    val worldUp = Vec3(0f, 1f, 0f)
    val right = forward.cross(worldUp).normalized()
    val up = right.cross(forward).normalized()
    val focal = min(w, h) * 1.15f

    fun toCam(p: Vec3): Vec3 {
        val d = p - camPos
        return Vec3(d.dot(right), d.dot(up), d.dot(forward))
    }

    fun project(camP: Vec3): Offset? {
        if (camP.z <= 0.3f) return null
        val s = focal / camP.z
        return Offset(w * 0.5f + camP.x * s, h * 0.52f - camP.y * s)
    }

    // Ground blueprint grid
    if (showGrid) {
        val gridHalf = 12
        val step = 2
        for (i in -gridHalf..gridHalf step step) {
            val isAxis = i == 0
            val col = if (isAxis) gridColor.copy(alpha = 0.55f) else gridColor.copy(alpha = 0.16f)
            val sw = if (isAxis) 1.8f else 1f
            val a1 = project(toCam(Vec3(i.toFloat(), 0f, -gridHalf.toFloat())))
            val b1 = project(toCam(Vec3(i.toFloat(), 0f, gridHalf.toFloat())))
            if (a1 != null && b1 != null) drawLine(col, a1, b1, strokeWidth = sw)

            val a2 = project(toCam(Vec3(-gridHalf.toFloat(), 0f, i.toFloat())))
            val b2 = project(toCam(Vec3(gridHalf.toFloat(), 0f, i.toFloat())))
            if (a2 != null && b2 != null) drawLine(col, a2, b2, strokeWidth = sw)
        }
    }

    // Collect transformed 3D faces across all visible entities
    val faces = ArrayList<Face3D>(entities.size * 12)
    val glowPoints = ArrayList<Triple<Offset, Float, Color>>()

    entities.forEach { entity ->
        if (playMode && entity.id in playState.collectedIds) return@forEach

        val isPlayer = entity.role == EntityRole.PLAYER.id
        val basePos = if (playMode && isPlayer) {
            playState.playerPos
        } else {
            Vec3(entity.x.toFloat(), entity.y.toFloat(), entity.z.toFloat())
        }

        val motion = MotionType.fromId(entity.motion)
        val phase = (entity.name.hashCode() and 0xFF) * 0.08f
        val animPos = when {
            playMode && isPlayer -> basePos
            motion == MotionType.FLOAT -> basePos + Vec3(0f, sin(timeSec * 2.2f + phase) * 0.42f, 0f)
            motion == MotionType.PATROL -> basePos + Vec3(sin(timeSec * 1.6f + phase) * 2.0f, 0f, 0f)
            else -> basePos
        }
        val animRot = (entity.rotY.toFloat() + if (motion == MotionType.SPIN) timeSec * 75f else 0f) * (PI / 180.0).toFloat()
        val pulseScale = if (motion == MotionType.PULSE) 1f + sin(timeSec * 3.4f + phase) * 0.12f else 1f
        val sx = entity.scaleX.toFloat() * pulseScale
        val sy = entity.scaleY.toFloat() * pulseScale
        val sz = entity.scaleZ.toFloat() * pulseScale
        val baseColor = parseHexToComposeColor(entity.colorHex, gridColor)
        val isSelected = entity.id == selectedEntityId

        // Soft bloom halo behind emissive/selected entities
        if (entity.emissive || isSelected || entity.role == EntityRole.GOAL.id) {
            val camCenter = toCam(animPos)
            project(camCenter)?.let { pt ->
                val radiusPx = (focal / max(camCenter.z, 2f)) * max(sx, sy) * 0.85f
                glowPoints.add(Triple(pt, radiusPx.coerceIn(14f, 110f), if (isSelected) Color.White else baseColor))
            }
        }

        val rawMesh = meshFaces(ShapeType.fromId(entity.shape))
        val cosR = cos(animRot)
        val sinR = sin(animRot)

        rawMesh.forEach { localVerts ->
            val worldVerts = localVerts.map { v ->
                val vx = v.x * sx
                val vy = v.y * sy
                val vz = v.z * sz
                Vec3(
                    animPos.x + vx * cosR - vz * sinR,
                    animPos.y + vy,
                    animPos.z + vx * sinR + vz * cosR,
                )
            }
            val camVerts = worldVerts.map { toCam(it) }
            if (camVerts.any { it.z <= 0.35f }) return@forEach

            // Compute face normal & directional shading
            val e1 = worldVerts[1] - worldVerts[0]
            val e2 = worldVerts[2] - worldVerts[0]
            val normal = e1.cross(e2).normalized()

            // Backface culling in view space
            val viewVec = (camPos - worldVerts[0]).normalized()
            if (!wireframe && normal.dot(viewVec) < -0.15f) return@forEach

            val ndl = max(0f, normal.dot(SUN_DIR))
            val shade = if (entity.emissive) 0.78f + ndl * 0.32f else 0.38f + ndl * 0.62f
            val fill = Color(
                red = (baseColor.red * shade).coerceIn(0f, 1f),
                green = (baseColor.green * shade).coerceIn(0f, 1f),
                blue = (baseColor.blue * shade).coerceIn(0f, 1f),
                alpha = if (wireframe) 0.14f else 0.96f,
            )
            val edge = when {
                isSelected -> Color.White
                wireframe -> baseColor.copy(alpha = 0.95f)
                entity.emissive -> baseColor.copy(alpha = 0.75f)
                else -> Color.Black.copy(alpha = 0.28f)
            }
            val avgDepth = camVerts.map { it.z }.average().toFloat()
            faces.add(Face3D(camVerts, fill, edge, avgDepth, entity.emissive))
        }
    }

    // Draw emissive bloom halos softly underneath geometry
    glowPoints.forEach { (pt, r, col) ->
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(col.copy(alpha = 0.28f), Color.Transparent),
                center = pt,
                radius = r,
            ),
            center = pt,
            radius = r,
        )
    }

    // Painter's algorithm sort (far -> near)
    faces.sortByDescending { it.depth }
    val path = Path()
    faces.forEach { face ->
        val pts = face.verts.mapNotNull { project(it) }
        if (pts.size < 3) return@forEach
        path.reset()
        path.moveTo(pts[0].x, pts[0].y)
        for (i in 1 until pts.size) {
            path.lineTo(pts[i].x, pts[i].y)
        }
        path.close()
        drawPath(path, color = face.fillColor)
        drawPath(
            path,
            color = face.strokeColor,
            style = Stroke(width = if (wireframe) 1.5f else 0.9f),
        )
    }

    // Draw corner axis gizmo (X coral, Y emerald, Z cyan)
    if (drawGizmo) {
        val origin = Offset(w - 58f, 64f)
        val gizmoLen = 28f
        val xDir = Vec3(right.x, up.x, forward.x) // project world X onto camera basis
        val axes = listOf(
            Triple(Vec3(1f, 0f, 0f), Color(0xFFFF6B4A), "X"),
            Triple(Vec3(0f, 1f, 0f), Color(0xFF34D399), "Y"),
            Triple(Vec3(0f, 0f, 1f), Color(0xFF22D3EE), "Z"),
        )
        axes.forEach { (axis, color, _) ->
            val end = Offset(
                origin.x + axis.dot(right) * gizmoLen,
                origin.y - axis.dot(up) * gizmoLen,
            )
            drawLine(color, origin, end, strokeWidth = 2.6f)
            drawCircle(color, radius = 3.5f, center = end)
        }
        // Avoid unused warning
        @Suppress("UNUSED_VARIABLE")
        val unused = xDir
    }
}

private fun meshFaces(shape: ShapeType): List<List<Vec3>> = when (shape) {
    ShapeType.CUBE -> boxFaces(0.5f, 0.5f, 0.5f)
    ShapeType.PLATFORM -> boxFaces(0.5f, 0.5f, 0.5f)
    ShapeType.PYRAMID -> pyramidFaces()
    ShapeType.CRYSTAL -> octahedronFaces()
    ShapeType.CYLINDER -> prismFaces(segments = 8)
    ShapeType.SPHERE -> sphereFaces()
    ShapeType.RING -> ringFaces(segments = 10)
    ShapeType.ARCH -> archFaces()
}

private fun boxFaces(hx: Float, hy: Float, hz: Float): List<List<Vec3>> {
    val v = arrayOf(
        Vec3(-hx, -hy, -hz), Vec3(hx, -hy, -hz), Vec3(hx, hy, -hz), Vec3(-hx, hy, -hz),
        Vec3(-hx, -hy, hz), Vec3(hx, -hy, hz), Vec3(hx, hy, hz), Vec3(-hx, hy, hz),
    )
    return listOf(
        listOf(v[4], v[5], v[6], v[7]), // front
        listOf(v[1], v[0], v[3], v[2]), // back
        listOf(v[5], v[1], v[2], v[6]), // right
        listOf(v[0], v[4], v[7], v[3]), // left
        listOf(v[7], v[6], v[2], v[3]), // top
        listOf(v[0], v[1], v[5], v[4]), // bottom
    )
}

private fun pyramidFaces(): List<List<Vec3>> {
    val apex = Vec3(0f, 0.5f, 0f)
    val b0 = Vec3(-0.5f, -0.5f, 0.5f)
    val b1 = Vec3(0.5f, -0.5f, 0.5f)
    val b2 = Vec3(0.5f, -0.5f, -0.5f)
    val b3 = Vec3(-0.5f, -0.5f, -0.5f)
    return listOf(
        listOf(b0, b1, apex),
        listOf(b1, b2, apex),
        listOf(b2, b3, apex),
        listOf(b3, b0, apex),
        listOf(b3, b2, b1, b0),
    )
}

private fun octahedronFaces(): List<List<Vec3>> {
    val top = Vec3(0f, 0.6f, 0f)
    val bot = Vec3(0f, -0.6f, 0f)
    val m0 = Vec3(0.42f, 0f, 0f)
    val m1 = Vec3(0f, 0f, -0.42f)
    val m2 = Vec3(-0.42f, 0f, 0f)
    val m3 = Vec3(0f, 0f, 0.42f)
    return listOf(
        listOf(m3, m0, top), listOf(m0, m1, top), listOf(m1, m2, top), listOf(m2, m3, top),
        listOf(m0, m3, bot), listOf(m1, m0, bot), listOf(m2, m1, bot), listOf(m3, m2, bot),
    )
}

private fun prismFaces(segments: Int): List<List<Vec3>> {
    val out = ArrayList<List<Vec3>>(segments + 2)
    val top = ArrayList<Vec3>(segments)
    val bot = ArrayList<Vec3>(segments)
    for (i in 0 until segments) {
        val a = (i * 2.0 * PI / segments).toFloat()
        val x = cos(a) * 0.48f
        val z = sin(a) * 0.48f
        top.add(Vec3(x, 0.5f, z))
        bot.add(Vec3(x, -0.5f, z))
    }
    for (i in 0 until segments) {
        val next = (i + 1) % segments
        out.add(listOf(bot[i], bot[next], top[next], top[i]))
    }
    out.add(top.reversed())
    return out
}

private fun sphereFaces(): List<List<Vec3>> {
    val out = ArrayList<List<Vec3>>()
    val stacks = 4
    val slices = 8
    val r = 0.5f
    for (i in 0 until stacks) {
        val phi1 = (i * PI / stacks - PI / 2.0).toFloat()
        val phi2 = ((i + 1) * PI / stacks - PI / 2.0).toFloat()
        for (j in 0 until slices) {
            val t1 = (j * 2.0 * PI / slices).toFloat()
            val t2 = ((j + 1) * 2.0 * PI / slices).toFloat()
            val p1 = Vec3(cos(phi1) * cos(t1) * r, sin(phi1) * r, cos(phi1) * sin(t1) * r)
            val p2 = Vec3(cos(phi1) * cos(t2) * r, sin(phi1) * r, cos(phi1) * sin(t2) * r)
            val p3 = Vec3(cos(phi2) * cos(t2) * r, sin(phi2) * r, cos(phi2) * sin(t2) * r)
            val p4 = Vec3(cos(phi2) * cos(t1) * r, sin(phi2) * r, cos(phi2) * sin(t1) * r)
            out.add(listOf(p1, p2, p3, p4))
        }
    }
    return out
}

private fun ringFaces(segments: Int): List<List<Vec3>> {
    val out = ArrayList<List<Vec3>>()
    val majorR = 0.45f
    val minorR = 0.12f
    for (i in 0 until segments) {
        val a1 = (i * 2.0 * PI / segments).toFloat()
        val a2 = ((i + 1) * 2.0 * PI / segments).toFloat()
        val o1 = Vec3(cos(a1) * (majorR + minorR), sin(a1) * (majorR + minorR), 0f)
        val o2 = Vec3(cos(a2) * (majorR + minorR), sin(a2) * (majorR + minorR), 0f)
        val i1 = Vec3(cos(a1) * (majorR - minorR), sin(a1) * (majorR - minorR), 0f)
        val i2 = Vec3(cos(a2) * (majorR - minorR), sin(a2) * (majorR - minorR), 0f)
        val dz = Vec3(0f, 0f, minorR)
        out.add(listOf(i1 + dz, o1 + dz, o2 + dz, i2 + dz))
        out.add(listOf(o1 - dz, i1 - dz, i2 - dz, o2 - dz))
        out.add(listOf(o1 + dz, o1 - dz, o2 - dz, o2 + dz))
        out.add(listOf(i2 + dz, i2 - dz, i1 - dz, i1 + dz))
    }
    return out
}

private fun archFaces(): List<List<Vec3>> {
    fun shiftedBox(cx: Float, cy: Float, hx: Float, hy: Float, hz: Float): List<List<Vec3>> =
        boxFaces(hx, hy, hz).map { f -> f.map { Vec3(it.x + cx, it.y + cy, it.z) } }
    return shiftedBox(-0.4f, -0.05f, 0.14f, 0.45f, 0.18f) +
        shiftedBox(0.4f, -0.05f, 0.14f, 0.45f, 0.18f) +
        shiftedBox(0f, 0.38f, 0.56f, 0.14f, 0.2f)
}
