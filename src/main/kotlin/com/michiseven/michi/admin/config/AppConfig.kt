package com.michiseven.michi.admin.config

import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

data class AppConfig(
    val appEnv: String,
    val host: String,
    val port: Int,
    val apiPrefix: String,
    val database: DatabaseConfig,
    val adminDatabase: DatabaseConfig = database.copy(
        readOnly = false,
        maximumPoolSize = 5,
        minimumIdle = 1
    ),
    val adminMigrationsEnabled: Boolean = false,
    val adminSessionTtlHours: Long = 12,
    val adminBootstrapEmail: String? = null,
    val adminBootstrapDisplayName: String? = null,
    val adminBootstrapPassword: String? = null,
    val michiPublicApiUrl: String,
    val adminCorsOrigin: String,
    val adminAuthMode: String
) {
    val isProduction: Boolean get() = appEnv.equals("production", ignoreCase = true)

    companion object {
        private fun loadDotEnv(): Map<String, String> {
            val envMap = mutableMapOf<String, String>()
            val candidatePaths = listOf(
                File(".env"),
                File("../backend/.env"),
                File("../.env"),
                File("../../backend/.env"),
                File("backend/.env")
            )
            for (file in candidatePaths) {
                if (file.exists() && file.isFile) {
                    try {
                        file.forEachLine { line ->
                            val trimmed = line.trim()
                            if (trimmed.isNotEmpty() && !trimmed.startsWith("#") && trimmed.contains("=")) {
                                val idx = trimmed.indexOf("=")
                                val key = trimmed.substring(0, idx).trim()
                                var value = trimmed.substring(idx + 1).trim()
                                if ((value.startsWith("\"") && value.endsWith("\"")) || (value.startsWith("'") && value.endsWith("'"))) {
                                    value = value.substring(1, value.length - 1)
                                }
                                if (!envMap.containsKey(key)) {
                                    envMap[key] = value
                                }
                            }
                        }
                    } catch (_: Exception) {
                        // ignore file read issues
                    }
                }
            }
            return envMap
        }

        fun load(): AppConfig {
            val dotEnv = loadDotEnv()
            fun getVal(key: String): String? {
                return System.getenv(key)?.trim()?.ifEmpty { null }
                    ?: dotEnv[key]?.trim()?.ifEmpty { null }
            }

            val appEnv = getVal("APP_ENV") ?: "development"
            val host = getVal("ADMIN_HOST")
                ?: getVal("HOST")
                ?: "127.0.0.1"
            val port = getVal("ADMIN_PORT")?.toIntOrNull()
                ?: 4100
            val rawPrefix = getVal("ADMIN_API_PREFIX")
                ?: "/api/admin"
            val apiPrefix = if (rawPrefix.startsWith("/")) rawPrefix else "/$rawPrefix"

            val michiPublicApiUrl = (getVal("MICHI_PUBLIC_API_URL")
                ?: "http://localhost:4000/api").removeSuffix("/")
            val adminCorsOrigin = getVal("ADMIN_CORS_ORIGIN")
                ?: "http://localhost:3100"
            val adminAuthMode = getVal("ADMIN_AUTH_MODE") ?: "disabled"

            val database = getVal("DATABASE_URL")?.let(::parsePostgresDatabaseUrl)
                ?: DatabaseConfig(
                    host = getVal("POSTGRES_HOST") ?: "127.0.0.1",
                    port = getVal("POSTGRES_PORT")?.toIntOrNull() ?: 5432,
                    databaseName = getVal("POSTGRES_DB") ?: "michi",
                    username = getVal("POSTGRES_USER") ?: "postgres",
                    password = getVal("POSTGRES_PASSWORD") ?: "",
                    ssl = getVal("DATABASE_SSL")?.toBooleanStrictOrNull() ?: false
                )

            val adminDatabase = getVal("ADMIN_DATABASE_URL")?.let(::parsePostgresDatabaseUrl)
                ?: database.copy(
                    host = getVal("ADMIN_POSTGRES_HOST") ?: database.host,
                    port = getVal("ADMIN_POSTGRES_PORT")?.toIntOrNull() ?: database.port,
                    databaseName = getVal("ADMIN_POSTGRES_DB") ?: database.databaseName,
                    username = getVal("ADMIN_POSTGRES_USER") ?: database.username,
                    password = getVal("ADMIN_POSTGRES_PASSWORD") ?: database.password,
                    ssl = getVal("ADMIN_DATABASE_SSL")?.toBooleanStrictOrNull() ?: database.ssl,
                    maximumPoolSize = 5,
                    minimumIdle = 1,
                    readOnly = false
                )
            val adminMigrationsEnabled = getVal("ADMIN_MIGRATIONS_ENABLED")
                ?.toBooleanStrictOrNull() ?: false
            val adminSessionTtlHours = getVal("ADMIN_SESSION_TTL_HOURS")?.toLongOrNull() ?: 12

            val config = AppConfig(
                appEnv = appEnv,
                host = host,
                port = port,
                apiPrefix = apiPrefix,
                database = database,
                adminDatabase = adminDatabase.copy(maximumPoolSize = 5, minimumIdle = 1, readOnly = false),
                adminMigrationsEnabled = adminMigrationsEnabled,
                adminSessionTtlHours = adminSessionTtlHours,
                adminBootstrapEmail = getVal("ADMIN_BOOTSTRAP_EMAIL"),
                adminBootstrapDisplayName = getVal("ADMIN_BOOTSTRAP_DISPLAY_NAME"),
                adminBootstrapPassword = getVal("ADMIN_BOOTSTRAP_PASSWORD"),
                michiPublicApiUrl = michiPublicApiUrl,
                adminCorsOrigin = adminCorsOrigin,
                adminAuthMode = adminAuthMode
            )

            EnvironmentValidator.validate(config)
            return config
        }
    }
}

internal fun parsePostgresDatabaseUrl(rawUrl: String): DatabaseConfig {
    val uri = URI(rawUrl)
    require(uri.scheme == "postgres" || uri.scheme == "postgresql") {
        "DATABASE_URL must use the postgres or postgresql scheme"
    }
    val credentials = (uri.rawUserInfo ?: "").split(":", limit = 2)
    val decode: (String) -> String = { URLDecoder.decode(it, StandardCharsets.UTF_8) }
    val query = uri.rawQuery.orEmpty().split("&")
        .filter { it.isNotBlank() }
        .associate { part ->
            val pair = part.split("=", limit = 2)
            decode(pair[0]) to decode(pair.getOrElse(1) { "" })
        }
    val ssl = query["ssl"]?.toBooleanStrictOrNull() == true ||
        query["sslmode"]?.lowercase() in setOf("require", "verify-ca", "verify-full")

    return DatabaseConfig(
        host = requireNotNull(uri.host) { "DATABASE_URL must include a host" },
        port = if (uri.port == -1) 5432 else uri.port,
        databaseName = decode(uri.rawPath.removePrefix("/")),
        username = decode(credentials.firstOrNull().orEmpty()),
        password = decode(credentials.getOrElse(1) { "" }),
        ssl = ssl
    )
}

data class DatabaseConfig(
    val host: String,
    val port: Int,
    val databaseName: String,
    val username: String,
    val password: String,
    val ssl: Boolean,
    val maximumPoolSize: Int = 10,
    val minimumIdle: Int = 2,
    val connectionTimeoutMs: Long = 10000,
    val readOnly: Boolean = true
) {
    fun safeJdbcUrl(): String {
        val sslParam = if (ssl) "?ssl=true&sslmode=require" else ""
        return "jdbc:postgresql://$host:$port/$databaseName$sslParam"
    }
}
