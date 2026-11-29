package com.ryujini.cleanshieldbrowser

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 다운로드 탐색기의 폴더 (v2.1.5, 요청 2).
 *
 * 앱 안 다운로드 영역을 파일 탐색기처럼 쓰기 위한 **폴더 갈피**입니다.
 *
 * 실제 파일은 지금까지처럼 Download 폴더(그리고 그 아래 CleanShield · JiniBrowser, 잠금 보관함은
 * 앱 전용 filesDir/locked)에 그대로 두고, **어느 폴더에 들어 있는지만** 여기에 적어 둡니다.
 * 이렇게 하면
 *  - DownloadManager 가 받은 파일처럼 지니브라우저가 소유하지 않은 파일도 폴더로 정리할 수 있고,
 *  - 폴더를 만들고·옮기고·이름을 바꾸는 일이 수백 MB 파일을 실제로 복사하지 않아 즉시 끝나며,
 *  - 파일이 사라지거나 앱 데이터를 지워도 원본 파일은 그대로 남습니다.
 *
 * 보관함(vault)은 두 개이고 각각 따로 적습니다.
 *  - [VAULT_PUBLIC] : 일반 다운로드 보관함
 *  - [VAULT_LOCKED] : 4자리 비밀번호로 잠근 보관함
 *
 * 파일 하나의 열쇠(key)는 일반 보관함이 "이름|크기"(소문자), 잠금 보관함이 "이름"입니다.
 * DownloadsStore 가 이름+크기로 중복을 걸러 내므로 같은 열쇠가 두 번 나오지 않습니다.
 */
object DownloadLibrary {

    const val VAULT_PUBLIC = "public"
    const val VAULT_LOCKED = "locked"

    private const val PREFS = "clean_shield"
    private const val MAX_NAME = 40

    /** 폴더 목록과 파일별 위치. placements 가 비어 있으면 모두 맨 위(전체)에 있습니다. */
    data class Snapshot(
        val folders: List<String>,
        val placements: Map<String, String>
    ) {
        /** 이 파일이 들어 있는 폴더("" 이면 맨 위). */
        fun folderOf(key: String): String = placements[key] ?: ""

        /** [parent] 바로 아래의 폴더들(이름순). */
        fun children(parent: String): List<String> =
            folders.filter { DownloadLibrary.parentOf(it) == parent }
                .sortedWith(compareBy({ it.lowercase() }))

        /** [folder] 바로 안에 있는 파일 수. */
        fun fileCount(folder: String): Int = placements.values.count { it == folder }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun prefKey(vault: String): String =
        if (vault == VAULT_LOCKED) "explorer_locked" else "explorer_public"

    // ------------------------------------------------------------- 읽기·쓰기

    fun snapshot(context: Context, vault: String): Snapshot {
        val raw = try {
            prefs(context).getString(prefKey(vault), null)
        } catch (t: Throwable) {
            null
        } ?: return Snapshot(emptyList(), emptyMap())

        val folders = ArrayList<String>()
        val placements = LinkedHashMap<String, String>()
        try {
            val root = JSONObject(raw)
            val array = root.optJSONArray("folders") ?: JSONArray()
            for (i in 0 until array.length()) {
                val path = normalize(array.optString(i))
                if (path.isNotBlank() && !folders.contains(path)) folders.add(path)
            }
            val files = root.optJSONObject("files") ?: JSONObject()
            val keys = files.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val folder = normalize(files.optString(key))
                if (key.isBlank() || folder.isBlank()) continue
                placements[key] = folder
            }
        } catch (t: Throwable) {
            return Snapshot(emptyList(), emptyMap())
        }
        return Snapshot(folders, placements)
    }

    private fun save(
        context: Context,
        vault: String,
        folders: List<String>,
        placements: Map<String, String>
    ) {
        try {
            val folderArray = JSONArray()
            for (path in folders) folderArray.put(path)
            val fileObject = JSONObject()
            for ((key, folder) in placements) fileObject.put(key, folder)
            val root = JSONObject().apply {
                put("folders", folderArray)
                put("files", fileObject)
            }
            prefs(context).edit().putString(prefKey(vault), root.toString()).apply()
        } catch (t: Throwable) {
            // 저장이 안 되면 폴더는 다음에 다시 만들어도 됩니다(파일은 그대로입니다).
        }
    }

    // ------------------------------------------------------------- 이름 규칙

    /** "드라마//2024/ " 같은 입력을 "드라마/2024" 로 다듬습니다. */
    fun normalize(raw: String): String =
        raw.trim().replace('\\', '/')
            .split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
            .joinToString("/")

    /** 폴더·파일 이름 하나로 쓸 수 있게 다듬습니다(구분자·빈 이름 제거). */
    fun cleanName(raw: String): String =
        raw.trim()
            .replace("/", " ")
            .replace("\\", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(MAX_NAME)

    fun parentOf(path: String): String =
        if (path.contains('/')) path.substringBeforeLast('/') else ""

    fun nameOf(path: String): String =
        if (path.contains('/')) path.substringAfterLast('/') else path

    private fun movePath(value: String, from: String, to: String): String = when {
        value == from -> to
        value.startsWith(from + "/") -> to + value.removePrefix(from)
        else -> value
    }

    // ------------------------------------------------------------- 폴더

    /** [parent] 아래에 [name] 폴더를 만듭니다. 이미 있으면 null. */
    fun createFolder(context: Context, vault: String, parent: String, name: String): String? {
        val clean = cleanName(name)
        if (clean.isEmpty()) return null
        val path = if (parent.isEmpty()) clean else parent + "/" + clean
        val snap = snapshot(context, vault)
        if (snap.folders.any { it.equals(path, ignoreCase = true) }) return null
        val folders = LinkedHashSet(snap.folders)
        var acc = ""
        for (part in path.split('/')) {
            acc = if (acc.isEmpty()) part else acc + "/" + part
            folders.add(acc)
        }
        save(context, vault, folders.toList(), snap.placements)
        return path
    }

    /** 폴더 이름을 바꾸고, 그 안 파일들의 위치도 함께 옮깁니다. 같은 이름이 있으면 null. */
    fun renameFolder(context: Context, vault: String, path: String, newName: String): String? {
        val clean = cleanName(newName)
        if (clean.isEmpty() || path.isEmpty()) return null
        val parent = parentOf(path)
        val target = if (parent.isEmpty()) clean else parent + "/" + clean
        if (target == path) return path
        val snap = snapshot(context, vault)
        if (snap.folders.any { it.equals(target, ignoreCase = true) && it != path }) return null
        val folders = snap.folders.map { movePath(it, path, target) }
        val placements = snap.placements.mapValues { (_, folder) -> movePath(folder, path, target) }
        save(context, vault, folders, placements)
        return target
    }

    /** 폴더를 다른 폴더 안으로 옮깁니다. 자기 하위로는 옮길 수 없습니다. */
    fun moveFolder(context: Context, vault: String, path: String, targetParent: String): Boolean {
        if (path.isEmpty()) return false
        if (targetParent == path) return true
        if (targetParent.startsWith(path + "/")) return false
        if (parentOf(path) == targetParent) return true
        val name = nameOf(path)
        val target = if (targetParent.isEmpty()) name else targetParent + "/" + name
        val snap = snapshot(context, vault)
        if (snap.folders.any { it.equals(target, ignoreCase = true) }) return false
        val folders = snap.folders.map { movePath(it, path, target) }
        val placements = snap.placements.mapValues { (_, folder) -> movePath(folder, path, target) }
        save(context, vault, folders, placements)
        return true
    }

    /**
     * 폴더를 지웁니다. 안에 있던 파일은 **지우지 않고** 바로 위 폴더로 올려 둡니다.
     * 돌려주는 값은 위로 옮겨진 파일 수입니다.
     */
    fun deleteFolder(context: Context, vault: String, path: String): Int {
        if (path.isEmpty()) return 0
        val parent = parentOf(path)
        val snap = snapshot(context, vault)
        var moved = 0
        val placements = LinkedHashMap<String, String>()
        for ((key, folder) in snap.placements) {
            if (folder == path || folder.startsWith(path + "/")) {
                moved++
                if (parent.isNotEmpty()) placements[key] = parent
            } else {
                placements[key] = folder
            }
        }
        val folders = snap.folders.filterNot { it == path || it.startsWith("$path/") }
        save(context, vault, folders, placements)
        return moved
    }

    /** 폴더 나무를 위에서 아래로(깊이 우선) 펼친 목록. 들여쓰기 단계도 함께 돌려줍니다. */
    fun tree(snap: Snapshot, exclude: String = ""): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>()
        fun walk(parent: String, depth: Int) {
            if (depth > 12) return
            for (child in snap.children(parent)) {
                if (exclude.isNotEmpty() && (child == exclude || child.startsWith("$exclude/"))) continue
                out.add(child to depth)
                walk(child, depth + 1)
            }
        }
        walk("", 0)
        return out
    }

    // ------------------------------------------------------------- 파일

    /** 파일을 [folder] 로 옮깁니다. 빈 문자열이면 맨 위로. */
    fun moveFile(context: Context, vault: String, key: String, folder: String) {
        val clean = normalize(folder)
        val snap = snapshot(context, vault)
        val placements = LinkedHashMap(snap.placements)
        if (clean.isEmpty()) placements.remove(key) else placements[key] = clean
        val folders = LinkedHashSet(snap.folders)
        var acc = ""
        for (part in clean.split('/')) {
            if (part.isEmpty()) continue
            acc = if (acc.isEmpty()) part else acc + "/" + part
            folders.add(acc)
        }
        save(context, vault, folders.toList(), placements)
    }

    /** 이름이 바뀐 파일의 폴더 위치를 새 열쇠로 옮겨 줍니다. */
    fun rekey(context: Context, vault: String, oldKey: String, newKey: String) {
        if (oldKey == newKey) return
        val snap = snapshot(context, vault)
        if (!snap.placements.containsKey(oldKey)) return
        val placements = LinkedHashMap<String, String>()
        for ((key, folder) in snap.placements) {
            when (key) {
                oldKey -> placements[newKey] = folder
                newKey -> {
                    // 새 열쇠가 이미 있으면 그대로 두고 옛 기록은 지웁니다.
                }
                else -> placements[key] = folder
            }
        }
        save(context, vault, snap.folders, placements)
    }

    /** 사라진 파일의 위치 기록을 지웁니다(파일은 이미 없음). */
    fun prune(context: Context, vault: String, alive: Set<String>) {
        val snap = snapshot(context, vault)
        if (snap.placements.isEmpty()) return
        val kept = snap.placements.filterKeys { alive.contains(it) }
        if (kept.size == snap.placements.size) return
        save(context, vault, snap.folders, kept)
    }
}
