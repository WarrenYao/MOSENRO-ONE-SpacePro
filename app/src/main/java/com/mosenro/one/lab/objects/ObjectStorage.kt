package com.mosenro.one.lab.objects

import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

internal object ObjectStorage {
    data class Archive(val layout: ObjectLayout, val undo: ObjectLayout?, val redo: ObjectLayout?,
                       val legacy: Boolean, val complete: Boolean)

    fun archive(raw: String): Archive {
        val record = JSONObject(raw)
        val current = decode(record)
        var complete = true
        fun history(name: String): ObjectLayout? {
            if (record.isNull(name)) return null
            return try { decode(record.getJSONObject(name)) } catch (_: Exception) {
                complete = false
                null
            }
        }
        val undo = history("undo")
        val redo = history("redo")
        return Archive(current, undo, redo, !record.has("schema"), complete)
    }

    fun encode(layout: ObjectLayout): JSONObject {
        val objects = JSONObject()
        layout.objects.forEach { (id, item) ->
            val ref = item.reference
            val record = JSONObject().put("kind", item.kind.name).put("title", item.title)
                .put("module", ref.module).put("resourceId", ref.id).put("version", ref.version)
                .put("provenance", ref.provenance.name).put("updatedAt", ref.updatedAt).put("issuer", ref.issuer)
                .put("sync", item.sync.name).put("closed", item.closed).put("favorite", item.favorite)
                .put("mode", item.mode?.name).put("showRelations", item.showRelations)
            item.configPart?.let { record.put("configPart", it) }
            if (item.pinned) record.put("pinned", true)
            item.stock?.let {
                record.put("stock", JSONObject().put("ticker", it.ticker).put("days", it.days)
                    .put("start", it.range.start.toString()).put("end", it.range.end.toString()))
            }
            objects.put(id, record)
        }
        val poses = JSONObject()
        layout.poses.forEach { (id, pose) -> poses.put(id, JSONArray(pose.values())) }
        val relations = JSONObject()
        layout.relationships.forEach { (id, link) ->
            relations.put(id, JSONObject().put("parent", link.parent).put("action", link.action.name)
                .put("returnPose", JSONArray(link.returnPose.values())))
        }
        return JSONObject().put("schema", 2).put("objects", objects).put("poses", poses)
            .put("relationships", relations)
            .also { data -> layout.deskHeightCm?.let { data.put("deskHeightCm", it) } }
    }

    fun decode(data: JSONObject): ObjectLayout {
        // Only R2 records lacked a schema. A truncated v2 record must not be
        // mistaken for R2 and silently discard all newly created objects.
        if (!data.has("schema") && !data.has("objects")) return migrate(data)
        require(data.getInt("schema") == 2)
        val source = data.getJSONObject("objects")
        val objects = source.keys().asSequence().associateWith { id ->
            val item = source.getJSONObject(id)
            val reference = ResourceRef(item.getString("module"), item.getString("resourceId"),
                item.getString("version"), Provenance.valueOf(item.getString("provenance")),
                item.optString("updatedAt").takeIf { it.isNotBlank() && it != "null" },
                item.optString("issuer").takeIf { it.isNotBlank() && it != "null" })
            val kind = ObjectKind.valueOf(item.getString("kind"))
            SpatialObject(id, kind, item.getString("title"), reference,
                SyncMode.valueOf(item.getString("sync")), item.optJSONObject("stock")?.let {
                    StockAnalysis(it.getString("ticker"), it.getInt("days"),
                        AnalysisRange(LocalDate.parse(it.getString("start")), LocalDate.parse(it.getString("end"))))
                }, item.optBoolean("closed"), item.optBoolean("favorite"),
                LinkMode.entries.firstOrNull { it.name == item.optString("mode") }, item.optBoolean("showRelations"),
                pinned = kind == ObjectKind.WIDGET && item.optBoolean("pinned"),
                configPart = if (item.has("configPart")) item.getString("configPart") else null)
        }.toMap()
        val positions = data.getJSONObject("poses")
        val poses = objects.keys.associateWith { positions.getJSONArray(it).pose() }
        val encodedRelations = data.getJSONObject("relationships")
        val relationships = encodedRelations.keys().asSequence().associateWith { id ->
            val relation = encodedRelations.getJSONObject(id)
            ObjectRelationship(relation.getString("parent"), relation.getJSONArray("returnPose").pose(),
                DropAction.valueOf(relation.getString("action")))
        }.toMap()
        val deskHeight = if (data.has("deskHeightCm")) {
            val cm = data.get("deskHeightCm")
            require(cm is Int && cm > 0)
            cm
        } else null
        val layout = ObjectLayout(objects, poses, relationships, deskHeight)
        require(ObjectKind.originals.all { objects[it.name]?.kind == it })
        require(positions.length() == objects.size)
        require(objects.values.all { (it.kind == ObjectKind.STOCK) == (it.stock != null) &&
            // Business groups preserve source versions without a stock synchronization mode.
            (it.kind == ObjectKind.GROUP && !it.isAssetGroup) == (it.mode != null) })
        require(relationships.all { (child, relation) ->
            child in objects && relation.parent in objects && child !in layout.ancestors(child)
        })
        return layout
    }

    private fun migrate(data: JSONObject): ObjectLayout {
        val defaults = ObjectLayout.initial()
        val poses = data.getJSONObject("poses")
        val current = defaults.copy(poses = defaults.poses.keys.associateWith { poses.getJSONArray(it).pose() })
        val target = data.optString("destination")
        val returned = data.optJSONArray("returnPose")?.pose()
        return if (target in setOf(ObjectKind.FOLDER.name, ObjectKind.BIN.name) && returned != null) {
            val action = if (target == ObjectKind.BIN.name) DropAction.IGNORE else DropAction.CONTAIN
            current.copy(relationships = mapOf(ObjectKind.REPORT.name to ObjectRelationship(target, returned, action)))
        } else current
    }

    private fun JSONArray.pose(): ObjectPose {
        require(length() == 8)
        val numbers = List(8) { getDouble(it).toFloat() }
        require(numbers.all(Float::isFinite))
        val (x, y, z, scale) = numbers
        require(scale > 0f)
        val (qx, qy, qz, qw) = numbers.drop(4)
        require(qx * qx + qy * qy + qz * qz + qw * qw in 0.9f..1.1f)
        return ObjectPose(x, y, z, scale, qx, qy, qz, qw).inBounds()
    }
}
