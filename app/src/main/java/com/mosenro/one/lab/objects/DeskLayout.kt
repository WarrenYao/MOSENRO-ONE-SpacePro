package com.mosenro.one.lab.objects

import kotlin.math.abs

private const val EYE = 1.65f
private const val DEPTH = 1.50f
private const val HALF_WIDTH = .18f
private const val HALF_HEIGHT = .17f

private fun project(pose: ObjectPose): ObjectPose {
    val ratio = DEPTH / -pose.z
    return pose.copy(x = pose.x * ratio, y = EYE + (pose.y - EYE) * ratio, z = -DEPTH, scale = pose.scale * ratio)
}

/** A seated-layout suggestion in the local Stage. Keep the assistant, pinned components,
 * user scale, rotation and calibrated containers. Commit only when all objects fit. */
internal fun ObjectLayout.arrangeOffice(assistant: ObjectPose?): ObjectLayout? {
    val movable = objects.values.filter { item ->
        visible(item.id) && !item.pinned && (item.widget != null || item.isAssetGroup ||
            item.reference.provenance == Provenance.AUTHORIZED)
    }.sortedByDescending { poses.getValue(it.id).scale }
    if (movable.isEmpty()) return this

    // Project occupied areas onto the suggested desk plane, using the same envelope as
    // the original outermost slots plus one card radius. Manual placement never uses this.
    val side = .86f + HALF_WIDTH
    val bottom = .98f - HALF_HEIGHT
    val top = 2.41f + HALF_HEIGHT
    val ids = movable.mapTo(mutableSetOf()) { it.id }
    val occupied = objects.values.filter { visible(it.id) && it.id !in ids && it.reference.provenance != Provenance.SIMULATED }
        .map { project(poses.getValue(it.id)) }.toMutableList()
    assistant?.let { occupied.add(project(it)) }
    occupied.add(ObjectPose(0f, EYE, -DEPTH)) // leave room for the home panel

    var result = this
    for (item in movable) {
        val old = poses.getValue(item.id)
        val w = HALF_WIDTH * old.scale
        val h = HALF_HEIGHT * old.scale
        fun clear(x: Float, y: Float) = abs(x) + w <= side && y - h >= bottom && y + h <= top &&
            occupied.none { abs(x - it.x) < w + HALF_WIDTH * it.scale && abs(y - it.y) < h + HALF_HEIGHT * it.scale }

        // Preserve familiar slots where available. Also try the free edges at the actual
        // projected scale of each card, so smaller cards can use space between those slots.
        val widget = item.widget != null
        val rows = if (widget) listOf(.98f, 2.41f, 1.40f, 1.99f) else listOf(2.41f, .98f, 1.99f, 1.40f)
        val pose = sequence {
            for (y in rows) for (x in listOf(-.22f, .22f, -.66f, .66f)) {
                if (clear(x, y)) yield(old.copy(x = x, y = y, z = -DEPTH))
            }
            for (x in listOf(-.86f, .86f)) if (clear(x, EYE)) yield(old.copy(x = x, y = EYE, z = -DEPTH))
            // Compact left-to-right. A small gap keeps touching projected edges apart.
            val gap = .001f
            val xs = (occupied.map { it.x + HALF_WIDTH * it.scale + w + gap } + (-side + w + gap)).distinct().sorted()
            val direction = if (widget) 1f else -1f
            val edge = if (widget) bottom else top
            val ys = (occupied.map { it.y + direction * (HALF_HEIGHT * it.scale + h + gap) } +
                (edge + direction * (h + gap))).distinct().sortedBy { it * direction }
            for (y in ys) for (x in xs) if (clear(x, y)) yield(old.copy(x = x, y = y, z = -DEPTH))
        }.firstOrNull() ?: return null
        occupied.add(pose)
        result = result.moving(item.id, pose)
    }
    return result
}

/**
 * Find a reading spot below the default front panel. This is a projection in the
 * seated Stage, not a measurement of OS window poses. A moved Planar window or
 * a different head position can still cover it, so the user previews it first.
 */
internal fun ObjectLayout.readingSpot(id: String, mounted: Set<String>, assistant: ObjectPose?): ObjectPose? {
    if (!visible(id) || id !in mounted || objects[id]?.pinned != false) return null
    val previous = poses.getValue(id)
    val occupied = mounted.asSequence().filter { it != id && visible(it) }.map { poses.getValue(it) }.toList()
    val projected = (occupied + listOfNotNull(assistant)).map(::project)
    // Use the same envelope as the desk organiser, with extra clearance for the
    // grab rail. Large cards can move back without changing their saved scale.
    val ratio = maxOf(1f, previous.scale / 1.15f)
    val size = previous.scale / ratio
    val w = HALF_WIDTH * size
    val h = HALF_HEIGHT * size
    val y = .68f
    val margin = .025f
    val offsets = sequence {
        yield(0f)
        for (other in projected) {
            val dx = HALF_WIDTH * other.scale + w + margin
            yield(other.x - dx)
            yield(other.x + dx)
        }
        yield(.56f - w)
        yield(-.56f + w)
    }
    return offsets.filter { abs(it) + w <= .56f }.sortedBy { abs(it) }.map { x ->
        previous.copy(x = x * ratio, y = EYE + (y - EYE) * ratio, z = -DEPTH * ratio)
    }.firstOrNull { next ->
        val x = next.x / ratio
        next.values().all(Float::isFinite) &&
            projected.none { abs(it.x - x) < HALF_WIDTH * it.scale + w + .01f &&
                abs(it.y - y) < HALF_HEIGHT * it.scale + h + .01f } &&
            occupied.none { it.contains(next) }
    }
}
