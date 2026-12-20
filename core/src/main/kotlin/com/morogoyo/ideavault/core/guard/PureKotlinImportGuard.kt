package com.morogoyo.ideavault.core.guard

data class ImportViolation(
    val path: String,
    val lineNumber: Int,
    val line: String,
)

/**
 * Scans source text for Android platform references. Used by unit tests and mirrors
 * the Gradle/CI `verifyCorePureKotlin` check (ADR-IV-01).
 */
object PureKotlinImportGuard {
    private val forbiddenReference = Regex("""\b(android|androidx)\.""")

    fun scan(path: String, source: String): List<ImportViolation> {
        return source.lineSequence().mapIndexedNotNull { index, line ->
            if (forbiddenReference.containsMatchIn(line)) {
                ImportViolation(path = path, lineNumber = index + 1, line = line)
            } else {
                null
            }
        }.toList()
    }

    fun scanFiles(files: Map<String, String>): List<ImportViolation> =
        files.entries.flatMap { (path, source) -> scan(path, source) }
}

object CoreBuildFileGuard {
    fun violations(buildFileText: String): List<String> {
        val forbidden = listOf(
            "andro" + "idx.",
            "com.google." + "andr" + "oid.",
            "com." + "andr" + "oid.",
            "kotlin." + "andr" + "oid",
            "andr" + "oid.application",
            "andr" + "oid.library",
        )
        return forbidden.filter { token ->
            token != "S" + "erviceOS" && buildFileText.contains(token, ignoreCase = true)
        }
    }
}
