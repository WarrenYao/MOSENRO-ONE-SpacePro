package com.mosenro.one.lab.objects

internal data class DropEvaluation(val policy: TargetPolicy?, val rejection: String?) {
    val allowed get() = policy != null && rejection == null
}

internal object ObjectRules {
    fun evaluate(layout: ObjectLayout, sourceId: String, targetId: String): DropEvaluation {
        val source = layout.objects[sourceId]
        val target = layout.objects[targetId]
        val policy = target?.targetPolicy
        val rejection = when {
            source == null || target == null -> "对象不可投递"
            source.pinned -> "先解锁此组件再投递"
            sourceId == targetId || sourceId in layout.ancestors(targetId) -> "不能形成循环引用"
            !layout.visible(sourceId) || !layout.visible(targetId) -> "对象不可投递"
            policy == null -> "目标不接收投递"
            policy.permission != ObjectPermission.LOCAL_WORKSPACE -> "缺少目标授权"
            source.kind !in policy.accepted -> "类型不兼容"
            source.kind == ObjectKind.REPORT && policy.action in setOf(DropAction.COMBINE, DropAction.APPEND) -> {
                val targets = if (target.isReportSet) layout.children(targetId).map(layout.objects::getValue)
                    else listOf(target)
                val ref = source.reference
                when {
                    ref.provenance != Provenance.AUTHORIZED || ref.issuer.isNullOrBlank() || targets.isEmpty() ||
                        targets.any { it.kind != ObjectKind.REPORT || it.reference.issuer != ref.issuer ||
                            it.reference.provenance != Provenance.AUTHORIZED } -> "请选择同一授权入口的正式报告"
                    targets.any { it.reference.id == ref.id && it.reference.module == ref.module &&
                        it.reference.version == ref.version } -> "组合已包含这份报告的相同版本"
                    else -> null
                }
            }
            policy.action == DropAction.COMBINE && (source.configPart != null || target.configPart != null) ->
                "请选择完整回测结果组合，配置摘录可独立收纳"
            policy.action == DropAction.COMBINE && source.kind == ObjectKind.BACKTEST ->
                if (source.reference.provenance == Provenance.AUTHORIZED && target.reference.provenance == Provenance.AUTHORIZED &&
                    source.reference.issuer == target.reference.issuer &&
                    (source.reference.id != target.reference.id || source.reference.version != target.reference.version)) null
                else "请选择同一获准来源的两个不同回测版本"
            policy.action == DropAction.COMBINE -> {
                val stock = requireNotNull(source.stock)
                val other = requireNotNull(target.stock)
                if (stock.ticker == other.ticker && stock.days == other.days) "同一标的需选不同周期" else null
            }
            policy.action == DropAction.APPEND -> validateGroup(
                requireNotNull(target.mode), stocks(layout, targetId) + requireNotNull(source.stock),
            )
            else -> null
        }
        return DropEvaluation(policy, rejection)
    }

    fun drop(
        layout: ObjectLayout, sourceId: String, targetId: String, before: ObjectPose,
        newId: () -> String, confirmed: Boolean = false,
    ): ObjectLayout? {
        val evaluation = evaluate(layout, sourceId, targetId)
        val policy = evaluation.policy ?: return null
        if (!evaluation.allowed || (policy.confirmationRequired && !confirmed)) return null
        if (policy.action != DropAction.COMBINE) {
            var next = layout.copy(relationships = layout.relationships +
                (sourceId to ObjectRelationship(targetId, before, policy.action)))
            if (policy.action == DropAction.APPEND) next = aligned(next, targetId)
            return next
        }

        val first = layout.objects.getValue(targetId)
        val next = layout.objects.getValue(sourceId)
        val backtests = first.kind == ObjectKind.BACKTEST
        val reports = first.kind == ObjectKind.REPORT
        val mode = if (backtests || reports) null else if (first.stock?.ticker == next.stock?.ticker) LinkMode.MULTI_PERIOD else LinkMode.PERIOD
        val groupId = newId()
        val label = if (reports) "联合阅读组" else if (backtests) "正式回测比较组" else if (mode == LinkMode.MULTI_PERIOD) "多周期组" else "比较组"
        val group = SpatialObject(groupId, ObjectKind.GROUP, uniqueTitle(layout, label),
            ResourceRef(if (reports) "workspace.reports" else if (backtests) "workspace.backtests" else "workspace", groupId, "1", Provenance.LOCAL), mode = mode)
        return aligned(layout.copy(
            objects = layout.objects + (groupId to group),
            poses = layout.poses + (groupId to layout.poses.getValue(targetId)),
            relationships = layout.relationships + linkedMapOf(
                targetId to ObjectRelationship(groupId, layout.poses.getValue(targetId), DropAction.COMBINE),
                sourceId to ObjectRelationship(groupId, before, DropAction.COMBINE),
            ),
        ), groupId)
    }

    /** Local references move together, or none move. User-selected order is retained. */
    fun batch(layout: ObjectLayout, ids: List<String>, destination: String?, makeId: () -> String): ObjectLayout? {
        if (ids.isEmpty() || ids.distinct().size != ids.size || destination in ids) return null
        if (ids.any { !layout.visible(it) }) return null
        if (destination == null) {
            if (ids.size < 2 || ids.any { layout.objects[it]?.kind != ObjectKind.REPORT }) return null
        } else if (layout.objects[destination]?.kind !in setOf(ObjectKind.FOLDER, ObjectKind.BIN)) return null
        var next = layout
        for (source in if (destination == null) ids.drop(1) else ids) {
            val target = destination ?: next.relationships[ids.first()]?.parent ?: ids.first()
            val origin = layout.poses[source] ?: return null
            next = drop(next, source, target, origin, makeId) ?: return null
        }
        return next
    }

    fun extract(layout: ObjectLayout, id: String, keepFavorite: Boolean): ObjectLayout? {
        val link = layout.relationships[id] ?: return null
        val group = layout.objects.getValue(link.parent)
        if (!group.isAssetGroup || layout.children(group.id).size > 2) return release(layout, id, keepFavorite)
        // A single remaining asset cannot form a comparison. Retain the other asset's shelf.
        val parent = layout.relationships[group.id]
        var next = layout.copy(objects = layout.objects + (group.id to group.copy(closed = true)),
            relationships = layout.relationships - group.id)
        for (child in layout.children(group.id)) {
            next = if (child == id || parent == null) release(next, child, child != id || keepFavorite)
            else next.copy(relationships = next.relationships + (child to parent.copy(
                returnPose = layout.relationships.getValue(child).returnPose)))
        }
        return next
    }

    private fun release(layout: ObjectLayout, id: String, keepFavorite: Boolean): ObjectLayout {
        val link = layout.relationships.getValue(id)
        val item = layout.objects.getValue(id)
        val pose = freePose(layout, link.returnPose, id)
        val extracted = layout.moving(id, pose)
        return extracted.copy(
            objects = extracted.objects + (id to item.copy(closed = false, favorite = item.favorite && keepFavorite)),
            relationships = extracted.relationships - id,
        )
    }

    fun split(layout: ObjectLayout, id: String): ObjectLayout? {
        if (layout.objects[id]?.kind != ObjectKind.GROUP) return null
        if (!layout.visible(id)) return null
        var next = layout.copy(objects = layout.objects + (id to layout.objects.getValue(id).copy(closed = true)))
        for (child in layout.children(id)) next = release(next, child, keepFavorite = true)
        return next
    }

    fun changeMode(layout: ObjectLayout, id: String, mode: LinkMode): ObjectLayout? {
        val item = layout.objects[id]?.takeIf { it.kind == ObjectKind.GROUP } ?: return null
        if (item.isAssetGroup || validateGroup(mode, stocks(layout, id)) != null) return null
        return aligned(layout.copy(objects = layout.objects + (id to item.copy(mode = mode))), id)
    }

    fun changeStock(layout: ObjectLayout, id: String, value: StockAnalysis): ObjectLayout? {
        val obj = layout.objects[id]?.takeIf { it.stock != null } ?: return null
        if (obj.stock?.ticker != value.ticker) return null
        val next = layout.copy(objects = layout.objects + (id to obj.copy(stock = value)))
        val parent = layout.relationships[id]?.parent ?: return next
        val mode = layout.objects[parent]?.mode ?: return next
        if (validateGroup(mode, stocks(next, parent)) != null) return null
        return aligned(next, parent, value)
    }

    fun uniqueTitle(layout: ObjectLayout, title: String): String {
        val names = layout.objects.values.mapTo(mutableSetOf(), SpatialObject::title)
        return if (title !in names) title else generateSequence(2) { it + 1 }
            .map { "$title $it" }.first { it !in names }
    }

    // New widgets start below the work windows, clear of saved poses. Never move an
    // existing item. These are seated local coordinates, not measured physical surfaces.
    fun widgetLanding(layout: ObjectLayout): ObjectPose? {
        val occupied = layout.poses.filterKeys(layout::visible).values
        return listOf(0f, .39f, -.39f, .76f, -.76f).map { x -> ObjectPose(x, 1.01f, -1.26f) }
            .firstOrNull { next -> occupied.none { next.distanceSquared(it) < .28f * .28f } }
    }

    fun freePose(layout: ObjectLayout, preferred: ObjectPose? = null, except: String? = null): ObjectPose {
        val available = layout.poses.filter { (id, _) -> id != except && layout.visible(id) }.values
        fun clear(candidate: ObjectPose) = available.none { it.distanceSquared(candidate) < 0.20f * 0.20f }
        if (preferred != null && clear(preferred)) return preferred
        // An occupied return slot changes position only, never the saved rotation or size.
        fun at(x: Float, y: Float, z: Float) = preferred?.copy(x = x, y = y, z = z) ?: ObjectPose(x, y, z)
        for (y in listOf(2.04f, 1.37f, 2.31f, 1.10f)) {
            for (x in listOf(-0.84f, -0.38f, 0.08f, 0.54f, 1.00f)) {
                val pose = at(x, y, -1.66f)
                if (clear(pose)) return pose
            }
        }
        // Each occupied position can exclude only one slot on this ray.
        for (layer in 0..available.size) {
            val candidate = at(0f, 1.35f, -1.95f - layer * 0.42f)
            if (clear(candidate)) return candidate
        }
        error("未能解析空间空位")
    }

    private fun aligned(layout: ObjectLayout, id: String, from: StockAnalysis? = null): ObjectLayout {
        val mode = layout.objects[id]?.mode ?: return layout
        if (mode != LinkMode.PERIOD && mode != LinkMode.DATES) return layout
        val children = layout.children(id).toSet()
        val anchor = from ?: stocks(layout, id).firstOrNull() ?: return layout
        return layout.copy(objects = layout.objects.mapValues { (key, item) ->
            val stock = item.stock
            if (key !in children || stock == null) item else item.copy(stock = when (mode) {
                LinkMode.PERIOD -> stock.copy(days = anchor.days)
                LinkMode.DATES -> stock.copy(range = anchor.range)
                else -> stock
            })
        })
    }

    private fun stocks(layout: ObjectLayout, id: String) = layout.children(id).mapNotNull { layout.objects[it]?.stock }

    private fun validateGroup(mode: LinkMode, members: List<StockAnalysis>): String? = when (mode) {
        LinkMode.PERIOD, LinkMode.DATES ->
            if (members.map { it.ticker }.distinct().size == members.size) null else "比较组需要不同标的"
        LinkMode.MULTI_PERIOD ->
            if (members.map { it.ticker }.distinct().size <= 1 && members.map { it.days }.distinct().size == members.size) {
                null
            } else "需要同一标的且周期各不相同"
        LinkMode.INDEPENDENT -> null
    }
}
