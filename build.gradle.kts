plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

val coreSourceRoot = layout.projectDirectory.dir("core/src")

tasks.register("verifyCorePureKotlin") {
    group = "verification"
    description = "Fails if any :core source file imports android.* or androidx.*."
    val sources = fileTree(coreSourceRoot) {
        include("**/*.kt", "**/*.kts", "**/*.java")
    }
    inputs.files(sources)
    doLast {
        val importPattern = Regex("""^\s*import\s+(android|androidx)\.""")
        val violations = mutableListOf<String>()
        sources.files.sortedBy { it.path }.forEach { file ->
            file.readLines().forEachIndexed { index, line ->
                if (importPattern.containsMatchIn(line)) {
                    violations += "${file.relativeTo(rootDir)}:${index + 1}: $line"
                }
            }
        }
        if (violations.isNotEmpty()) {
            throw GradleException(
                buildString {
                    appendLine(":core must stay pure Kotlin (ADR-IV-01). Forbidden imports:")
                    violations.forEach { appendLine("  $it") }
                },
            )
        }
        logger.lifecycle("verifyCorePureKotlin: scanned ${sources.files.size} files; no android/androidx imports.")
    }
}

tasks.register("hygieneCheck") {
    group = "verification"
    description = "Fails if public-repo hygiene rules are violated."
    doLast {
        val forbidden = listOf(
            "S" + "erviceOS",
            "N" + "oble Digital",
            "N" + "oble Beacon",
            "service" + "os-crm-angular",
            "wp" + "_crm_general",
            "vps" + "-setup-ai",
            "jenkins" + "-image",
            "C" + "ontabo",
        )
        val skipDirs = setOf(".git", ".gradle", "build", ".idea", ".kotlin")
        val hits = mutableListOf<String>()
        rootDir.walkTopDown()
            .onEnter { dir -> dir.name !in skipDirs }
            .filter { it.isFile }
            .filter { file ->
                val name = file.name.lowercase()
                name.endsWith(".kt") || name.endsWith(".kts") || name.endsWith(".xml") ||
                    name.endsWith(".md") || name.endsWith(".yml") || name.endsWith(".yaml") ||
                    name.endsWith(".toml") || name.endsWith(".properties") || name.endsWith(".java") ||
                    name.endsWith(".sh") || name.endsWith(".txt")
            }
            .forEach { file ->
                val text = file.readText()
                forbidden.forEach { term ->
                    if (text.contains(term, ignoreCase = true)) {
                        hits += "${file.relativeTo(rootDir)} contains a forbidden internal reference"
                    }
                }
            }
        if (hits.isNotEmpty()) {
            throw GradleException(hits.joinToString(separator = "\n"))
        }
        logger.lifecycle("hygieneCheck: no forbidden internal references found.")
    }
}

subprojects {
    tasks.matching { it.name == "check" }.configureEach {
        dependsOn(rootProject.tasks.named("verifyCorePureKotlin"))
    }
}
