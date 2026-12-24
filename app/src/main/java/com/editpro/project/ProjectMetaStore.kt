package com.editpro.project

import android.content.Context
import java.io.File
import java.nio.charset.StandardCharsets

object ProjectMetaStore {
    const val META_SUFFIX = ".editpro.meta.json"
    const val PROJECTS_DIR_NAME = "projects"

    private val UNSAFE_NAME_REGEX = Regex("[^A-Za-z0-9 _-]")

    fun safeProjectName(name: String): String =
        name.replace(UNSAFE_NAME_REGEX, "_").trim().ifEmpty { "Untitled" }

    fun projectsDir(context: Context): File = File(context.filesDir, PROJECTS_DIR_NAME)

    fun metaFile(projectsDir: File, projectName: String): File =
        File(projectsDir, "${safeProjectName(projectName)}$META_SUFFIX")

    fun metaFile(context: Context, projectName: String): File =
        metaFile(projectsDir(context), projectName)

    fun save(projectsDir: File, projectName: String, meta: ProjectMeta): Boolean = runCatching {
        if (!projectsDir.exists()) projectsDir.mkdirs()
        val target = metaFile(projectsDir, projectName)
        val payload = meta.toJson()
        val tmp = File(projectsDir, "${target.name}.tmp")
        tmp.writeText(payload, StandardCharsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeText(payload, StandardCharsets.UTF_8)
            tmp.delete()
        }
        true
    }.getOrDefault(false)

    fun save(context: Context, projectName: String, meta: ProjectMeta): Boolean =
        save(projectsDir(context), projectName, meta)

    fun load(projectsDir: File, projectName: String): ProjectMeta {
        val target = metaFile(projectsDir, projectName)
        if (!target.exists() || !target.isFile) return ProjectMeta()
        return runCatching {
            ProjectMeta.fromJson(target.readText(StandardCharsets.UTF_8))
        }.getOrElse {
            ProjectMeta()
        }
    }

    fun load(context: Context, projectName: String): ProjectMeta =
        load(projectsDir(context), projectName)

    fun delete(projectsDir: File, projectName: String): Boolean {
        val target = metaFile(projectsDir, projectName)
        return if (target.exists()) target.delete() else false
    }

    fun delete(context: Context, projectName: String): Boolean =
        delete(projectsDir(context), projectName)

    fun exists(projectsDir: File, projectName: String): Boolean =
        metaFile(projectsDir, projectName).isFile

    fun exists(context: Context, projectName: String): Boolean =
        exists(projectsDir(context), projectName)
}
