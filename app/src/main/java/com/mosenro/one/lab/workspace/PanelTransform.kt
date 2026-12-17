package com.mosenro.one.lab.workspace

import com.mosenro.one.lab.objects.ObjectPose

/** The interaction lab uses the same near-plane convention as the office Stage. */
internal fun ObjectPose.transform(dx: Float, dy: Float, dz: Float, factor: Float): ObjectPose {
    val moved = copy(x = x + dx, y = y + dy, z = z + dz, scale = scale * factor)
    if (!moved.x.isFinite() || !moved.y.isFinite() || !moved.z.isFinite() ||
        !moved.scale.isFinite() || moved.scale <= 0f) return this
    return moved.inBounds()
}
