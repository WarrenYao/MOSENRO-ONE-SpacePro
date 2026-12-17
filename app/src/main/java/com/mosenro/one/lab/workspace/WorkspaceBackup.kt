package com.mosenro.one.lab.workspace

import android.app.backup.BackupAgentHelper
import android.app.backup.FullBackupDataOutput
import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.IOException

/** Keep platform rules and the sole staged file aligned. Key/value backup has no helpers. */
class WorkspaceBackup : BackupAgentHelper() {
    override fun onFullBackup(data: FullBackupDataOutput) {
        val stage = AtomicFile(File(filesDir, NAME))
        try {
            val content = PortableWorkspace.encode(PortableWorkspace.files.associateWith { file ->
                val current = getSharedPreferences(file, MODE_PRIVATE).all
                if (file == WINDOWS_FILE || file == OBJECTS_FILE) {
                    // A damaged XML can look empty to SharedPreferences. Never publish a
                    // replacement snapshot while recoverable records still need local repair.
                    val shadow = getSharedPreferences("${file}_local_copy", MODE_PRIVATE).all
                    require(shadow.keys.all { key -> key.startsWith("damaged:") || key in current })
                }
                current
            })
            val stream = stage.startWrite()
            try {
                stream.write(content.toByteArray())
                stage.finishWrite(stream)
            } catch (error: Exception) {
                stage.failWrite(stream)
                throw error
            }
            if (!stage.baseFile.isFile || stage.baseFile.readText() != content) throw IOException()
            super.onFullBackup(data)
        } catch (_: Exception) {
            // Don't replace a working system backup with a partial document or log private fields.
            throw IOException("Cannot prepare the workspace backup")
        } finally {
            stage.delete()
        }
    }

    override fun onRestoreFinished() {
        super.onRestoreFinished()
        val received = File(filesDir, NAME)
        if (received.isFile && !received.renameTo(File(noBackupFilesDir, NAME))) {
            throw IOException("Cannot stage the workspace for verification")
        }
    }

    companion object {
        private const val NAME = "workspace-transfer-v1.json"

        /** Validate the entire package before applying anything. Missing-key imports are
         * resumable after an interrupted restore and never replace locally changed values. */
        internal fun restorePending(context: Context, journals: Map<String, LayoutJournal>, notice: (String) -> Unit) {
            val pending = File(context.noBackupFilesDir, NAME)
            if (!pending.isFile) return
            if (journals.values.any { !it.writable }) {
                notice("本机布局尚未安全留存，迁移已暂停。请检查存储空间。")
                return
            }
            val sections = try {
                PortableWorkspace.decode(pending.readText())
            } catch (_: Exception) {
                notice("迁移包校验未通过，原件留存本机。请检查原设备。")
                return
            }
            for ((name, values) in sections) {
                val local = context.getSharedPreferences(name, MODE_PRIVATE)
                val editor = local.edit()
                for ((key, value) in values) {
                    if (local.contains(key) || journals[name]?.canImport(key) == false) continue
                    when (value) {
                        is String -> editor.putString(key, value)
                        is Int -> editor.putInt(key, value)
                        is Float -> editor.putFloat(key, value)
                        is Boolean -> editor.putBoolean(key, value)
                        is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
                    }
                }
                if (!editor.commit()) {
                    notice("迁移未写完，请检查存储空间后重新打开应用。")
                    return
                }
            }
            if (pending.delete()) notice("已导入布局。企业资源需重新连接并核验权限。")
            else notice("布局已导入，迁移副本暂未清理。")
        }
    }
}
