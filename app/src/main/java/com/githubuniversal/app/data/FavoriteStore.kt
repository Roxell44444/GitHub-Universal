package com.githubuniversal.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object FavoriteStore {
    private const val PREFS = "github_universal_local"
    private const val KEY_FAVORITES = "favorite_repositories"

    fun load(context: Context): List<GitHubRepository> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_FAVORITES, "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    add(
                        GitHubRepository(
                            id = item.optLong("id"),
                            fullName = item.optString("fullName"),
                            description = item.optString("description"),
                            language = item.optString("language").takeUnless { it == "null" || it.isBlank() },
                            stars = item.optInt("stars"),
                            defaultBranch = item.optString("defaultBranch").ifBlank { "main" },
                            htmlUrl = item.optString("htmlUrl")
                        )
                    )
                }
            }.filter { it.fullName.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    fun save(context: Context, repositories: List<GitHubRepository>) {
        val array = JSONArray()
        repositories.distinctBy { it.id }.forEach { repository ->
            array.put(
                JSONObject()
                    .put("id", repository.id)
                    .put("fullName", repository.fullName)
                    .put("description", repository.description)
                    .put("language", repository.language)
                    .put("stars", repository.stars)
                    .put("defaultBranch", repository.defaultBranch)
                    .put("htmlUrl", repository.htmlUrl)
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_FAVORITES, array.toString())
            .apply()
    }
}
