package com.morogoyo.ideavault.core.project

import com.morogoyo.ideavault.core.Idea
import com.morogoyo.ideavault.core.Project
import com.morogoyo.ideavault.core.ProjectId
import com.morogoyo.ideavault.core.ai.ProjectSuggestion

/**
 * Keyword / content / recency matcher. Suggestions are never applied silently.
 */
class ProjectSuggestionEngine {
    fun suggest(
        idea: Idea,
        projects: List<Project>,
        recentlyAssigned: List<ProjectId> = emptyList(),
        dismissedProjectIds: Set<ProjectId> = emptySet(),
    ): ProjectSuggestion? {
        if (idea.deleted || idea.projectId != null) return null
        val haystack = idea.searchableText().lowercase()
        if (haystack.isBlank()) return null
        val active = projects.filter { project ->
            !project.archived && project.id !in dismissedProjectIds
        }
        if (active.isEmpty()) return null
        val recencyRank = recentlyAssigned.withIndex().associate { it.value to it.index }
        val scored = active.mapNotNull { project ->
            val score = score(project, haystack, recencyRank[project.id])
            if (score <= 0.0) null else project to score
        }.sortedWith(
            compareByDescending<Pair<Project, Double>> { it.second }
                .thenBy { it.first.name.lowercase() },
        )
        val best = scored.firstOrNull() ?: return null
        return ProjectSuggestion(
            projectId = best.first.id.value,
            label = best.first.name,
            confidence = best.second.coerceAtMost(1.0),
            ideaId = idea.id.value,
            reason = "Matched project keywords in this idea",
        )
    }

    private fun score(project: Project, haystack: String, recencyIndex: Int?): Double {
        val tokens = tokensFor(project)
        val hits = tokens.count { token -> containsWord(haystack, token) }
        if (hits == 0 && recencyIndex == null) return 0.0
        val keywordScore = if (tokens.isEmpty()) 0.0 else hits.toDouble() / tokens.size.toDouble()
        val recencyBoost = when (recencyIndex) {
            null -> 0.0
            0 -> 0.25
            1 -> 0.15
            else -> 0.05
        }
        val combined = keywordScore + recencyBoost
        return if (hits == 0 && recencyBoost < 0.25) 0.0 else combined
    }

    private fun containsWord(haystack: String, token: String): Boolean {
        val pattern = Regex("(?:^|[^\\p{L}\\p{N}])${Regex.escape(token)}(?:$|[^\\p{L}\\p{N}])")
        return pattern.containsMatchIn(haystack)
    }

    private fun tokensFor(project: Project): List<String> {
        val nameTokens = project.name.lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .map { it.trim() }
            .filter { it.length >= 3 }
        val extras = DEFAULT_KEYWORDS[project.id.value].orEmpty()
        return (nameTokens + extras).distinct()
    }

    companion object {
        private val DEFAULT_KEYWORDS: Map<String, List<String>> = mapOf(
            "work" to listOf("work", "office", "client", "meeting", "deadline"),
            "personal" to listOf("personal", "home", "family", "health"),
            "side-projects" to listOf("side", "hobby", "weekend", "prototype"),
        )
    }
}
