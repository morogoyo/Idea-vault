plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.bouncycastle.bcprov)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.sqlite.jdbc)
}

tasks.register("verifyCorePureKotlin") {
    group = "verification"
    description = "Fails if :core references Android APIs or declares Android dependencies."
    val sources = fileTree("src") {
        include("**/*.kt", "**/*.kts", "**/*.java")
    }
    val buildFile = layout.projectDirectory.file("build.gradle.kts")
    inputs.files(sources)
    inputs.file(buildFile)
    doLast {
        val referencePattern = Regex("""\b(android|androidx)\.""")
        val violations = mutableListOf<String>()
        sources.files.sortedBy { it.path }.forEach { file ->
            file.readLines().forEachIndexed { index, line ->
                if (referencePattern.containsMatchIn(line)) {
                    violations += "${file.relativeTo(rootDir)}:${index + 1}: $line"
                }
            }
        }
        val buildText = buildFile.asFile.readText()
        val forbiddenBuildTokens = listOf(
            "andr" + "oidx.",
            "com.google." + "android.",
            "com." + "android.",
            "kotlin." + "android",
            "android." + "application",
            "android." + "library",
        )
        forbiddenBuildTokens.forEach { token ->
            if (buildText.contains(token, ignoreCase = true)) {
                violations += "core/build.gradle.kts declares a non-pure-Kotlin dependency or plugin"
            }
        }
        if (violations.isNotEmpty()) {
            throw GradleException(
                buildString {
                    appendLine(":core must stay pure Kotlin (ADR-IV-01). Violations:")
                    violations.forEach { appendLine("  $it") }
                },
            )
        }
        logger.lifecycle("verifyCorePureKotlin: scanned ${sources.files.size} files; no Android references.")
    }
}

tasks.named("check") {
    dependsOn(tasks.named("verifyCorePureKotlin"))
}
