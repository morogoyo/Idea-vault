package com.morogoyo.ideavault.core

@JvmInline
value class IdeaId(val value: String) {
    init {
        require(value.isNotBlank()) { "IdeaId must not be blank" }
    }
}

@JvmInline
value class ProjectId(val value: String) {
    init {
        require(value.isNotBlank()) { "ProjectId must not be blank" }
    }
}

@JvmInline
value class DeviceId(val value: String) {
    init {
        require(value.isNotBlank()) { "DeviceId must not be blank" }
    }
}

@JvmInline
value class BlobHash(val sha256: String) {
    init {
        require(SHA256.matches(sha256)) { "BlobHash must be a lowercase hex SHA-256" }
    }

    companion object {
        private val SHA256 = Regex("^[0-9a-f]{64}$")
    }
}
