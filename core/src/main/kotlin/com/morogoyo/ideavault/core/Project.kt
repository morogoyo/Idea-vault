package com.morogoyo.ideavault.core

data class Project(
    val id: ProjectId,
    val name: String,
    val archived: Boolean = false,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
) {
    init {
        require(name.isNotBlank()) { "Project name must not be blank" }
        require(createdAtEpochMs >= 0) { "createdAtEpochMs must be >= 0" }
        require(updatedAtEpochMs >= createdAtEpochMs) { "updatedAtEpochMs must be >= createdAtEpochMs" }
    }
}

/**
 * Generic seed labels for a new vault. Names are local labels only.
 */
object DefaultProjects {
    val seeds: List<Project> = listOf(
        Project(ProjectId("work"), "Work"),
        Project(ProjectId("personal"), "Personal"),
        Project(ProjectId("side-projects"), "Side Projects"),
    )
}
