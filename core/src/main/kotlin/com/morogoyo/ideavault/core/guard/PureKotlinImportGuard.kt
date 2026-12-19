package com.morogoyo.ideavault.core.guard

data class ImportViolation(
    val path: String,
    val lineNumber: Int,
    val line: String,
)

/**
 * Scans source text for Android platform imports. Used by unit tests and mirrors
 * the Gradle/CI `verifyCorePureKotlin` check (ADR-IV-01).
 */
object PureKotlinImportGuard {
    private val forbiddenImport = Regex("""^\s*import\s+(android|androidx)\.""")

    fun scan(path: String, source: String): List<ImportViolation> {
        return source.lineSequence().mapIndexedNotNull { index, line ->
            if (forbiddenImport.containsMatchIn(line)) {
                ImportViolation(path = path, lineNumber = index + 1, line = line)
            } else {
                null
            }
        }.toList()
    }

    fun scanFiles(files: Map<String, String>): List<ImportViolation> =
        files.entries.flatMap { (path, source) -> scan(path, source) }
}
