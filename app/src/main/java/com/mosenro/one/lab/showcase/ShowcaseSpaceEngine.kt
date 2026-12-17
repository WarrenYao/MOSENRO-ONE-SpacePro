package com.mosenro.one.lab.showcase

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mosenro.one.lab.office.DeskPane
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

internal const val SHOWCASE_STAGE = "MosenroShowcaseFullStage"

internal data class SpatialPose3D(
    val x: Float,
    val y: Float,
    val z: Float,
    val scale: Float = 1f,
    val yawDeg: Float = 0f,
    val pitchDeg: Float = 0f,
)

internal data class FloatingPanelItem(
    val uid: String,
    val kind: String,
    val itemId: String,
    val initialTab: String? = null,
    val pose: SpatialPose3D,
)

internal enum class DropOutcome {
    PLACED,
    TRASHED,
    MERGED,
    ASK_JARVIS,
}

internal data class DropResult(
    val outcome: DropOutcome,
    val targetUid: String? = null,
    val message: String = "",
)

/**
 * Pure 3D spatial math for the Full-Space (StageStyle.Mixed) MOSENRO ONE executive workspace.
 * Coordinate system: PICO Spatial SDK right-handed meters (+X right, +Y up, -Z forward from user).
 */
internal object ShowcaseSpaceMath {
    val TRASH_POSE = SpatialPose3D(x = 0f, y = 1.06f, z = -0.94f)
    val DEFAULT_ORB_POSE = SpatialPose3D(x = 0.44f, y = 1.18f, z = -0.92f)

    const val EYE_Y_M = 1.56f
    const val TRASH_RADIUS_M = 0.36f
    const val TRASH_Y_THRESHOLD_M = 1.12f
    const val MERGE_RADIUS_M = 0.44f
    const val ORB_DROP_RADIUS_M = 0.34f
    const val MIN_SCALE = 0.60f
    const val MAX_SCALE = 2.10f

    fun defaultDeskPose(pane: DeskPane): SpatialPose3D = when (pane) {
        DeskPane.LEFT -> SpatialPose3D(x = -0.94f, y = 1.56f, z = -1.30f, scale = 1.38f, yawDeg = 24f, pitchDeg = 0f)
        DeskPane.CENTER -> SpatialPose3D(x = 0f, y = 1.56f, z = -1.46f, scale = 1.38f, yawDeg = 0f, pitchDeg = 0f)
        DeskPane.RIGHT -> SpatialPose3D(x = 0.94f, y = 1.56f, z = -1.30f, scale = 1.38f, yawDeg = -24f, pitchDeg = 0f)
    }

    /** Compute Y-axis yaw (degrees) so a panel at (x, z) faces the user horizontally. */
    fun faceUserYawDeg(x: Float, z: Float): Float {
        val dist = hypot(x.toDouble(), z.toDouble())
        if (dist < 0.05) return 0f
        return (atan2((-x).toDouble(), (-z).toDouble()) * 180.0 / PI).toFloat().coerceIn(-58f, 58f)
    }

    /**
     * Compute X-axis pitch (degrees) so a panel dragged high or low always tilts directly toward
     * the user's eye level (EYE_Y_M) with zero roll. Positive pitch tilts the front normal downward.
     */
    fun faceUserPitchDeg(x: Float, y: Float, z: Float): Float {
        val horiz = hypot(x.toDouble(), z.toDouble())
        if (horiz < 0.05) return 0f
        val dy = (EYE_Y_M - y).toDouble()
        return (-atan2(dy, horiz) * 180.0 / PI).toFloat().coerceIn(-38f, 38f)
    }

    fun distance3D(a: SpatialPose3D, b: SpatialPose3D): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        val dz = a.z - b.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    fun clampScale(scale: Float): Float =
        if (!scale.isFinite() || scale <= 0f) 1f else scale.coerceIn(MIN_SCALE, MAX_SCALE)

    fun clampPose(pose: SpatialPose3D): SpatialPose3D {
        val cx = pose.x.coerceIn(-1.65f, 1.65f)
        val cy = pose.y.coerceIn(0.76f, 2.25f)
        val cz = pose.z.coerceIn(-2.25f, -0.62f)
        return pose.copy(
            x = cx,
            y = cy,
            z = cz,
            scale = clampScale(pose.scale),
            yawDeg = faceUserYawDeg(cx, cz),
            pitchDeg = faceUserPitchDeg(cx, cy, cz),
        )
    }

    fun isOverTrash(pose: SpatialPose3D): Boolean =
        distance3D(pose, TRASH_POSE) <= TRASH_RADIUS_M || pose.y <= TRASH_Y_THRESHOLD_M

    fun isOverOrb(pose: SpatialPose3D, orbPose: SpatialPose3D): Boolean =
        distance3D(pose, orbPose) <= ORB_DROP_RADIUS_M

    fun canMergeKinds(a: FloatingPanelItem, b: FloatingPanelItem): Boolean {
        if (a.uid == b.uid || a.itemId == b.itemId) return false
        return (a.kind == "quote" && b.kind == "quote") || (a.kind == "run" && b.kind == "run")
    }

    fun findMergeTarget(dragged: FloatingPanelItem, others: List<FloatingPanelItem>): FloatingPanelItem? =
        others
            .filter { canMergeKinds(dragged, it) }
            .map { it to distance3D(dragged.pose, it.pose) }
            .filter { (_, d) -> d <= MERGE_RADIUS_M }
            .minByOrNull { (_, d) -> d }
            ?.first

    /**
     * Spawn a newly pulled-out 3D floating panel strictly IN FRONT of all desk panels (including angled
     * side corners) and right beside the user's hand in the exact pull direction.
     */
    fun spawnPoseForPull(
        sourcePose: SpatialPose3D,
        pullDir: String,
        existingCount: Int,
        frontmostDeskZ: Float = sourcePose.z,
    ): SpatialPose3D {
        val dirSign = when (pullDir) {
            "left" -> -1f
            "right" -> 1f
            else -> 0f
        }
        val cascade = existingCount % 3
        val offsetX = if (dirSign != 0f) dirSign * (0.30f + cascade * 0.08f) else (cascade - 1) * 0.24f
        val targetX = (sourcePose.x + offsetX).coerceIn(-1.15f, 1.15f)
        val targetY = (sourcePose.y - cascade * 0.03f).coerceIn(1.22f, 1.85f)
        // Account for angled side panels (~0.22m corner protrusion) so pulled floats NEVER spawn behind them!
        val minFrontZ = maxOf(sourcePose.z, frontmostDeskZ) + 0.30f + cascade * 0.03f
        val targetZ = minFrontZ.coerceIn(-1.08f, -0.76f)
        return clampPose(SpatialPose3D(x = targetX, y = targetY, z = targetZ, scale = 1.28f))
    }
}

/**
 * Full-Space 3D workspace controller managing the 3 curved desk panels, all pulled-out 6DoF
 * floating panels, 3D trash drop-to-close, 3D proximity merge, and 3D Jarvis orb drop-to-read.
 */
internal class ShowcaseSpaceController {
    var leftDeskPose by mutableStateOf(ShowcaseSpaceMath.defaultDeskPose(DeskPane.LEFT))
    var centerDeskPose by mutableStateOf(ShowcaseSpaceMath.defaultDeskPose(DeskPane.CENTER))
    var rightDeskPose by mutableStateOf(ShowcaseSpaceMath.defaultDeskPose(DeskPane.RIGHT))
    var orbPose by mutableStateOf(ShowcaseSpaceMath.DEFAULT_ORB_POSE)
    var orbFollow by mutableStateOf(false)

    val floatingPanels = mutableStateListOf<FloatingPanelItem>()
    // Per-pane inline detail view (Direct tap switches in-place; horizontal pull spawns 3D float)
    val inlineViews = mutableStateMapOf<DeskPane, Pair<String, String>>()

    fun openInline(pane: DeskPane, kind: String, itemId: String) {
        inlineViews[pane] = kind to itemId
    }

    fun closeInline(pane: DeskPane) {
        inlineViews.remove(pane)
    }

    var draggingUid by mutableStateOf<String?>(null)
    var hoverTrash by mutableStateOf(false)
    var hoverMergeTargetUid by mutableStateOf<String?>(null)
    var hoverOrb by mutableStateOf(false)
    var statusBanner by mutableStateOf("")

    // Non-Compose live poses for 90fps direct ECS TransformComponent updates (zero per-frame recomposition!)
    private val liveFloatPoses = HashMap<String, SpatialPose3D>()
    private val liveDeskPoses = HashMap<DeskPane, SpatialPose3D>()
    private var liveOrbPose: SpatialPose3D = ShowcaseSpaceMath.DEFAULT_ORB_POSE

    private var nextSeq = 1

    fun currentFloatPose(uid: String): SpatialPose3D? =
        liveFloatPoses[uid] ?: floatingPanels.firstOrNull { it.uid == uid }?.pose

    fun deskPose(pane: DeskPane): SpatialPose3D = when (pane) {
        DeskPane.LEFT -> leftDeskPose
        DeskPane.CENTER -> centerDeskPose
        DeskPane.RIGHT -> rightDeskPose
    }

    fun moveDeskLive(pane: DeskPane, dx: Float, dy: Float, dz: Float, scaleFactor: Float = 1f): SpatialPose3D {
        val cur = liveDeskPoses[pane] ?: deskPose(pane)
        val next = ShowcaseSpaceMath.clampPose(
            cur.copy(x = cur.x + dx, y = cur.y + dy, z = cur.z + dz, scale = cur.scale * scaleFactor),
        )
        liveDeskPoses[pane] = next
        return next
    }

    fun commitDesk(pane: DeskPane) {
        val next = liveDeskPoses.remove(pane) ?: return
        when (pane) {
            DeskPane.LEFT -> leftDeskPose = next
            DeskPane.CENTER -> centerDeskPose = next
            DeskPane.RIGHT -> rightDeskPose = next
        }
    }

    fun moveOrbLive(dx: Float, dy: Float, dz: Float): SpatialPose3D {
        val next = ShowcaseSpaceMath.clampPose(
            liveOrbPose.copy(x = liveOrbPose.x + dx, y = liveOrbPose.y + dy, z = liveOrbPose.z + dz),
        )
        liveOrbPose = next
        return next
    }

    fun commitOrb() {
        orbPose = liveOrbPose
    }

    fun resetDeskLayout() {
        liveDeskPoses.clear()
        leftDeskPose = ShowcaseSpaceMath.defaultDeskPose(DeskPane.LEFT)
        centerDeskPose = ShowcaseSpaceMath.defaultDeskPose(DeskPane.CENTER)
        rightDeskPose = ShowcaseSpaceMath.defaultDeskPose(DeskPane.RIGHT)
        orbPose = ShowcaseSpaceMath.DEFAULT_ORB_POSE
        liveOrbPose = orbPose
        statusBanner = "已重置全空间三窗布局与 3D 光球位置"
    }

    fun openOrFocusFloating(
        kind: String,
        itemId: String,
        tab: String? = null,
        pullDir: String = "center",
        sourcePane: DeskPane = DeskPane.CENTER,
    ): FloatingPanelItem {
        val existingIdx = floatingPanels.indexOfFirst { it.kind == kind && it.itemId == itemId }
        if (existingIdx >= 0) {
            val existing = floatingPanels[existingIdx]
            val bumped = existing.copy(
                initialTab = tab ?: existing.initialTab,
                pose = existing.pose.copy(z = (existing.pose.z + 0.04f).coerceAtMost(-0.88f)),
            )
            floatingPanels[existingIdx] = bumped
            return bumped
        }
        val uid = "fp-${nextSeq++}-$kind-$itemId"
        val origin = liveDeskPoses[sourcePane] ?: deskPose(sourcePane)
        val frontmostDeskZ = maxOf(
            (liveDeskPoses[DeskPane.LEFT] ?: leftDeskPose).z,
            (liveDeskPoses[DeskPane.CENTER] ?: centerDeskPose).z,
            (liveDeskPoses[DeskPane.RIGHT] ?: rightDeskPose).z,
        )
        val item = FloatingPanelItem(
            uid = uid,
            kind = kind,
            itemId = itemId,
            initialTab = tab,
            pose = ShowcaseSpaceMath.spawnPoseForPull(origin, pullDir, floatingPanels.size, frontmostDeskZ),
        )
        floatingPanels.add(item)
        return item
    }

    fun closeFloating(uid: String) {
        liveFloatPoses.remove(uid)
        floatingPanels.removeAll { it.uid == uid }
        if (draggingUid == uid) clearDragState()
    }

    fun clearAllFloating() {
        liveFloatPoses.clear()
        floatingPanels.clear()
        clearDragState()
        statusBanner = "已清空全部悬浮窗"
    }

    fun scaleFloating(uid: String, factor: Float) {
        val idx = floatingPanels.indexOfFirst { it.uid == uid }
        if (idx < 0) return
        val cur = floatingPanels[idx]
        val basePose = liveFloatPoses[uid] ?: cur.pose
        val next = basePose.copy(scale = ShowcaseSpaceMath.clampScale(basePose.scale * factor))
        liveFloatPoses[uid] = next
        floatingPanels[idx] = cur.copy(pose = next)
    }

    fun beginDrag(uid: String) {
        floatingPanels.firstOrNull { it.uid == uid }?.let { liveFloatPoses[uid] = it.pose }
        draggingUid = uid
        updateDragTargets(uid)
    }

    /** Zero-recomposition direct ECS move: updates livePose without mutating floatingPanels per frame. */
    fun moveFloatingLive(uid: String, dx: Float, dy: Float, dz: Float, scaleFactor: Float = 1f): SpatialPose3D? {
        val cur = currentFloatPose(uid) ?: return null
        val nextPose = ShowcaseSpaceMath.clampPose(
            cur.copy(
                x = cur.x + dx,
                y = cur.y + dy,
                z = cur.z + dz,
                scale = cur.scale * scaleFactor,
            ),
        )
        liveFloatPoses[uid] = nextPose
        updateDragTargets(uid)
        return nextPose
    }

    private fun updateDragTargets(uid: String) {
        val baseItem = floatingPanels.firstOrNull { it.uid == uid } ?: return
        val curPose = liveFloatPoses[uid] ?: baseItem.pose
        val liveItem = baseItem.copy(pose = curPose)
        val newTrash = ShowcaseSpaceMath.isOverTrash(curPose)
        val newMerge = if (newTrash) null else ShowcaseSpaceMath.findMergeTarget(liveItem, floatingPanels)?.uid
        val newOrb = !newTrash && newMerge == null && ShowcaseSpaceMath.isOverOrb(curPose, liveOrbPose)
        if (hoverTrash != newTrash) hoverTrash = newTrash
        if (hoverMergeTargetUid != newMerge) hoverMergeTargetUid = newMerge
        if (hoverOrb != newOrb) hoverOrb = newOrb
    }

    fun endDrag(uid: String, sc: ShowcaseState): DropResult {
        val idx = floatingPanels.indexOfFirst { it.uid == uid }
        if (idx < 0) {
            clearDragState()
            return DropResult(DropOutcome.PLACED)
        }
        val finalPose = liveFloatPoses.remove(uid) ?: floatingPanels[idx].pose
        val item = floatingPanels[idx].copy(pose = finalPose)
        floatingPanels[idx] = item

        val overTrash = ShowcaseSpaceMath.isOverTrash(finalPose)
        val mergeTarget = if (overTrash) null else ShowcaseSpaceMath.findMergeTarget(item, floatingPanels)
        val overOrb = !overTrash && mergeTarget == null && ShowcaseSpaceMath.isOverOrb(finalPose, liveOrbPose)
        clearDragState()

        if (overTrash) {
            floatingPanels.removeAll { it.uid == uid }
            val msg = "已拖入垃圾桶关闭：${resolveShowcaseLabel(item.itemId).second}"
            statusBanner = msg
            return DropResult(DropOutcome.TRASHED, message = msg)
        }
        if (mergeTarget != null) {
            val merged = when (mergeTarget.kind) {
                "quote" -> sc.addQuotePeer(mergeTarget.itemId, item.itemId)
                "run" -> sc.addRunPeer(mergeTarget.itemId, item.itemId)
                else -> false
            }
            if (merged) {
                floatingPanels.removeAll { it.uid == uid }
                val targetIdx = floatingPanels.indexOfFirst { it.uid == mergeTarget.uid }
                if (targetIdx >= 0 && mergeTarget.kind == "run") {
                    floatingPanels[targetIdx] = floatingPanels[targetIdx].copy(initialTab = "curve")
                }
                val msg = "✦ 已合并为同图对比（最多 3 条）：${resolveShowcaseLabel(mergeTarget.itemId).second}"
                statusBanner = msg
                return DropResult(DropOutcome.MERGED, targetUid = mergeTarget.uid, message = msg)
            }
        }
        if (overOrb) {
            sc.activeItemId = item.itemId
            val msg = "✦ 已交给贾维斯解读：${resolveShowcaseLabel(item.itemId).second}"
            statusBanner = msg
            return DropResult(DropOutcome.ASK_JARVIS, message = msg)
        }
        return DropResult(DropOutcome.PLACED)
    }

    fun cancelDrag() = clearDragState()

    private fun clearDragState() {
        draggingUid = null
        hoverTrash = false
        hoverMergeTargetUid = null
        hoverOrb = false
    }
}
