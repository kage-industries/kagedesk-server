package suwayomi.tachidesk.server

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import android.app.Application
import android.content.Context
import com.typesafe.config.Config
import io.github.config4k.toConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import org.jetbrains.exposed.v1.core.SortOrder
import suwayomi.tachidesk.graphql.types.AuthMode
import suwayomi.tachidesk.graphql.types.DatabaseType
import suwayomi.tachidesk.graphql.types.DownloadConversion
import suwayomi.tachidesk.graphql.types.SettingsDownloadConversionHeaderType
import suwayomi.tachidesk.graphql.types.SettingsDownloadConversionType
import suwayomi.tachidesk.manga.impl.extension.repoMatchRegex
import suwayomi.tachidesk.server.settings.BooleanSetting
import suwayomi.tachidesk.server.settings.DisableableDoubleSetting
import suwayomi.tachidesk.server.settings.DisableableIntSetting
import suwayomi.tachidesk.server.settings.DurationSetting
import suwayomi.tachidesk.server.settings.EnumSetting
import suwayomi.tachidesk.server.settings.IntSetting
import suwayomi.tachidesk.server.settings.ListSetting
import suwayomi.tachidesk.server.settings.MapSetting
import suwayomi.tachidesk.server.settings.MigratedConfigValue
import suwayomi.tachidesk.server.settings.PathSetting
import suwayomi.tachidesk.server.settings.SettingGroup
import suwayomi.tachidesk.server.settings.SettingsRegistry
import suwayomi.tachidesk.server.settings.StringSetting
import uy.kohesive.injekt.injectLazy
import xyz.nulldev.ts.config.GlobalConfigManager
import xyz.nulldev.ts.config.SystemPropertyOverridableConfigModule
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

val mutableConfigValueScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

const val SERVER_CONFIG_MODULE_NAME = "server"

val serverConfig: ServerConfig by lazy { GlobalConfigManager.module() }

private val application: Application by injectLazy()

@OptIn(ExperimentalCoroutinesApi::class)
fun <T> subscribeTo(
    flow: Flow<T>,
    ignoreInitialValue: Boolean = true,
    onChange: suspend (value: T) -> Unit,
) {
    val actualFlow =
        if (ignoreInitialValue) {
            flow.drop(1)
        } else {
            flow
        }
    actualFlow.distinctUntilChanged().conflate().onEach { onChange(it) }.launchIn(mutableConfigValueScope)
}

// Settings are ordered by "protoNumber".
class ServerConfig(
    getConfig: () -> Config,
) : SystemPropertyOverridableConfigModule(
        getConfig,
        SERVER_CONFIG_MODULE_NAME,
    ) {
    val ip: MutableStateFlow<String> by StringSetting(
        protoNumber = 1,
        group = SettingGroup.NETWORK,
        privacySafe = true,
        defaultValue = "0.0.0.0",
        pattern = "^((25[0-5]|(2[0-4]|1\\d|[1-9]|)\\d)\\.?\\b){4}$".toRegex(),
        excludeFromBackup = true,
    )

    val port: MutableStateFlow<Int> by IntSetting(
        protoNumber = 2,
        group = SettingGroup.NETWORK,
        privacySafe = true,
        defaultValue = 4567,
        min = 1,
        max = 65535,
        excludeFromBackup = true,
    )

    val socksProxyEnabled: MutableStateFlow<Boolean> by BooleanSetting(
        protoNumber = 3,
        group = SettingGroup.PROXY,
        privacySafe = true,
        defaultValue = false,
    )

    val socksProxyVersion: MutableStateFlow<Int> by IntSetting(
        protoNumber = 4,
        group = SettingGroup.PROXY,
        privacySafe = true,
        defaultValue = 5,
        min = 4,
        max = 5,
    )

    val socksProxyHost: MutableStateFlow<String> by StringSetting(
        protoNumber = 5,
        group = SettingGroup.PROXY,
        privacySafe = false,
        defaultValue = "",
    )

    val socksProxyPort: MutableStateFlow<String> by StringSetting(
        protoNumber = 6,
        group = SettingGroup.PROXY,
        privacySafe = false,
        defaultValue = "",
    )

    val socksProxyUsername: MutableStateFlow<String> by StringSetting(
        protoNumber = 7,
        group = SettingGroup.PROXY,
        privacySafe = false,
        defaultValue = "",
        excludeFromBackup = true,
    )

    val socksProxyPassword: MutableStateFlow<String> by StringSetting(
        protoNumber = 8,
        group = SettingGroup.PROXY,
        privacySafe = false,
        defaultValue = "",
        excludeFromBackup = true,
    )

    val downloadAsCbz: MutableStateFlow<Boolean> by BooleanSetting(
        protoNumber = 15,
        group = SettingGroup.DOWNLOADER,
        privacySafe = true,
        defaultValue = false,
    )

    val downloadsPath: MutableStateFlow<String> by PathSetting(
        protoNumber = 16,
        group = SettingGroup.DOWNLOADER,
        privacySafe = false,
        defaultValue = "",
        mustExist = true,
        excludeFromBackup = true,
    )

    val autoDownloadNewChapters: MutableStateFlow<Boolean> by BooleanSetting(
        protoNumber = 17,
        group = SettingGroup.DOWNLOADER,
        privacySafe = true,
        defaultValue = false,
    )

    val excludeEntryWithUnreadChapters: MutableStateFlow<Boolean> by BooleanSetting(
        protoNumber = 18,
        group = SettingGroup.DOWNLOADER,
        privacySafe = true,
        defaultValue = true,
        description = "Exclude entries with unread chapters from auto-download",
    )

    @Deprecated("Will get removed", replaceWith = ReplaceWith("autoDownloadNewChaptersLimit"))
    val autoDownloadAheadLimit: MutableStateFlow<Int> by MigratedConfigValue(
        protoNumber = 19,
        group = SettingGroup.DOWNLOADER,
        privacySafe = true,
        defaultValue = 0,
        deprecated =
            SettingsRegistry.SettingDeprecated.Migrate.ConfigValue(
                replaceWith = "autoDownloadNewChaptersLimit",
                message = "Replaced with autoDownloadNewChaptersLimit",
                migrateConfigValue = { it.unwrapped() as? Int }
            ),
        readMigrated = { autoDownloadNewChaptersLimit.value },
        setMigrated = { autoDownloadNewChaptersLimit.value = it },
    )

    val autoDownloadNewChaptersLimit: MutableStateFlow<Int> by DisableableIntSetting(
        protoNumber = 20,
        group = SettingGroup.DOWNLOADER,
        privacySafe = true,
        defaultValue = 0,
        min = 0,
        description = "Maximum number of new chapters to auto-download",
    )

    val autoDownloadIgnoreReUploads: MutableStateFlow<Boolean> by BooleanSetting(
        protoNumber = 21,
        group = SettingGroup.DOWNLOADER,
        privacySafe = true,
        defaultValue = false,
        description = "Ignore re-uploaded chapters from auto-download",
    )

    @Deprecated("Will get removed", replaceWith = ReplaceWith("extensionStores"))
    val extensionRepos: MutableStateFlow<List<String>> by MigratedConfigValue(
        protoNumber = 22,
        group = SettingGroup.EXTENSION,
        privacySafe = false,
        defaultValue = emptyList(),
        deprecated =
            SettingsRegistry.SettingDeprecated.Migrate.ConfigValue(
                replaceWith = "extensionStores",
                message = "Replaced with addExtensionStore and removeExtensionStore mutations",
                migrateConfigValue = {
                    @Suppress("UNCHECKED_CAST")
                    (it.unwrapped() as? List<String>)
                        ?.map {
                            if (it.contains("github.com")) {
                                it.replace(repoMatchRegex) {
                                    "https://raw.githubusercontent.com/${it.groupValues[2]}/${it.groupValues[3]}/" +
                                        (it.groupValues.getOrNull(4)?.ifBlank { null } ?: "repo") +
                                        "/" +
                                        (it.groupValues.getOrNull(5)?.ifBlank { null } ?: "index.min.json")
                                }
                            } else {
                                it
                            }
                        }
                },
            ),
        readMigrated = { extensionStores.value },
        setMigrated = { extensionStores.value = it.distinct() },
        typeInfo =
            SettingsRegistry.PartialTypeInfo(
                specificType = "List<String>",
            ),
    )

    val maxSourcesInParallel: MutableStateFlow<Int> by IntSetting(
        protoNumber = 23,
        group = SettingGroup.EXTENSION,
        privacySafe = true,
        defaultValue = 6,
        min = 1,
        max = 20,
        description =
            "How many different sources can do requests (library update, downloads) in parallel. " +
                "Library update/downloads are grouped by source and all manga of a source are updated/downloaded synchronously",
    )

    val excludeUnreadChapters: MutableStateFlow<Boolean> by BooleanSetting(
        protoNumber = 24,
        group = SettingGroup.LIBRARY_UPDATES,
        privacySafe = true,
        defaultValue = true,
    )

    val excludeNotStarted: MutableStateFlow<Boolean> by BooleanSetting(
        protoNumber = 25,
        group = SettingGroup.LIBRARY_UPDATES,
        privacySafe = true,
        defaultValue = true,
    )

    val excludeCompleted: MutableStateFlow<Boolean> by BooleanSetting(
        protoNumber = 26,
        group = SettingGroup.LIBRARY_UPDATES,
        privacySafe = true,
        defaultValue = true,
    )

    val globalUpdateInterval: MutableStateFlow<Double> by DisableableDoubleSetting(
        protoNumber = 27,
        group = SettingGroup.LIBRARY_UPDATES,
        privacySafe = true,
        defaultValue = 12.hours.inWholeHours.toDouble(),
        min = 6.0,
        description = "Time in hours",
    )

    val updateMangas: MutableStateFlow<Boolean> by BooleanSetting(
        protoNumber = 28,
        group = SettingGroup.LIBRARY_UPDATES,
        privacySafe = true,
        defaultValue = false,
        description = "Update manga metadata and thumbnail along with the chapter list update during the library update.",
    )

    @Deprecated("Will get removed", replaceWith = ReplaceWith("authMode"))
    val basicAuthEnabled: MutableStateFlow<Boolean> by MigratedConfigValue(
        protoNumber = 29,
        group = SettingGroup.AUTH,
        privacySafe = true,
        defaultValue = false,
        deprecated =
            SettingsRegistry.SettingDeprecated.Migrate.ConfigValue(
                replaceWith = "authMode",
                message = "Removed - prefer authMode",
                migrateConfigValue = {
                    if (it.unwrapped() as? Boolean == true) {
                        AuthMode.BASIC_AUTH.name
                    } else {
                        null
                    }
                }
            ),
        readMigrated = { authMode.value == AuthMode.BASIC_AUTH },
        setMigrated = { authMode.value = if (it) AuthMode.BASIC_AUTH else AuthMode.NONE },
        typeInfo =
            SettingsRegistry.PartialTypeInfo(
                restoreLegacy = { value ->
                    value.takeIf { authMode.value == AuthMode.NONE }
                },
            ),
    )

    val authUsername: MutableStateFlow<String> by StringSetting(
        protoNumber = 30,
        group = SettingGroup.AUTH,
        privacySafe = false,
        defaultValue = "",
        excludeFromBackup = true,
    )

    val authPassword: MutableStateFlow<String> by StringSetting(
        protoNumber = 31,
        group = SettingGroup.AUTH,
        privacySafe = false,
        defaultValue = "",
        excludeFromBackup = true,
    )

    val debugLogsEnabled: MutableStateFlow<Boolean> by BooleanSetting(
        protoNumber = 32,
        group = SettingGroup.MISC,
        privacySafe = true,
        defaultValue = false,
    )

    @Deprecated("Removed - does not do anything")
    val gqlDebugLogsEnabled: MutableStateFlow<Boolean> by MigratedConfigValue(
        protoNumber = 33,
        group = SettingGroup.MISC,
        privacySafe = true,
        defaultValue = false,
        deprecated =
            SettingsRegistry.SettingDeprecated.Remove(
                message = "Removed - does not do anything",
            ),
    )

    val maxLogFiles: MutableStateFlow<Int> by IntSetting(
        protoNumber = 35,
        group = SettingGroup.MISC,
        privacySafe = true,
        defaultValue = 31,
        min = 0,
        description = "The max number of days to keep files before they get deleted",
    )

    private val logbackSizePattern = "^[0-9]+(|kb|KB|mb|MB|gb|GB)$".toRegex()
    val maxLogFileSize: MutableStateFlow<String> by StringSetting(
        protoNumber = 36,
        group = SettingGroup.MISC,
        privacySafe = true,
        defaultValue = "10mb",
        pattern = logbackSizePattern,
        description = "Maximum log file size - values: 1 (bytes), 1KB (kilobytes), 1MB (megabytes), 1GB (gigabytes)",
    )

    val maxLogFolderSize: MutableStateFlow<String> by StringSetting(
        protoNumber = 37,
        group = SettingGroup.MISC,
        privacySafe = true,
        defaultValue = "100mb",
        pattern = logbackSizePattern,
        description = "Maximum log folder size - values: 1 (bytes), 1KB (kilobytes), 1MB (megabytes), 1GB (gigabytes)",
    )

    val localSourcePath: MutableStateFlow<String> by PathSetting(
        protoNumber = 42,
        group = SettingGroup.LOCAL_SOURCE,
        privacySafe = false,
        defaultValue = "",
        mustExist = true,
        excludeFromBackup = true,
    )

    val flareSolverrEnabled: MutableStateFlow<Boolean> by BooleanSetting(
        protoNumber = 43,
        group = SettingGroup.CLOUDFLARE,
        privacySafe = true,
        defaultValue = false,
        excludeFromBackup = true,
    )

    val flareSolverrUrl: MutableStateFlow<String> by StringSetting(
        protoNumber = 44,
        group = SettingGroup.CLOUDFLARE,
        privacySafe = false,
        defaultValue = "http://localhost:8191",
    )

    val flareSolverrTimeout: MutableStateFlow<Int> by IntSetting(
        protoNumber = 45,
        group = SettingGroup.CLOUDFLARE,
        privacySafe = true,
        defaultValue = 60.seconds.inWholeSeconds.toInt(),
        min = 0,
        description = "Time in seconds",
    )

    val flareSolverrSessionName: MutableStateFlow<String> by StringSetting(
        protoNumber = 46,
        group = SettingGroup.CLOUDFLARE,
        privacySafe = false,
        defaultValue = "suwayomi",
    )

    val flareSolverrSessionTtl: MutableStateFlow<Int> by IntSetting(
        protoNumber = 47,
        group = SettingGroup.CLOUDFLARE,
        privacySafe = true,
        defaultValue = 15.minutes.inWholeMinutes.toInt(),
        min = 0,
        description = "Time in minutes",
    )

    val flareSolverrAsResponseFallback: MutableStateFlow<Boolean> by BooleanSetting(
        protoNumber = 48,
        group = SettingGroup.CLOUDFLARE,
        privacySafe = true,
        defaultValue = false,
    )

    val authMode: MutableStateFlow<AuthMode> by EnumSetting(
        protoNumber = 56,
        group = SettingGroup.AUTH,
        privacySafe = true,
        defaultValue = AuthMode.NONE,
        enumClass = AuthMode::class,
        typeInfo = SettingsRegistry.PartialTypeInfo(imports = listOf("suwayomi.tachidesk.graphql.types.AuthMode")),
        excludeFromBackup = true,
    )

    fun createDownloadConversionsMap(protoNumber: Int, key: String) = MapSetting<String, DownloadConversion>(
        protoNumber = protoNumber,
        group = SettingGroup.DOWNLOADER,
        privacySafe = false,
        defaultValue = emptyMap(),
        typeInfo =
            SettingsRegistry.PartialTypeInfo(
                specificType = "List<SettingsDownloadConversionType>",
                interfaceType = "List<SettingsDownloadConversion>",
                convertToGqlType = { value ->
                    @Suppress("UNCHECKED_CAST")
                    val castedValue = value as Map<String, DownloadConversion>

                    castedValue.map {
                        SettingsDownloadConversionType(
                            it.key,
                            it.value.target,
                            it.value.compressionLevel,
                            it.value.callTimeout,
                            it.value.connectTimeout,
                            it.value.headers?.map { header ->
                                SettingsDownloadConversionHeaderType(
                                    header.key,
                                    header.value,
                                )
                            },
                        )
                    }
                },
                convertToInternalType = { list ->
                    @Suppress("UNCHECKED_CAST")
                    val castedList = list as List<SettingsDownloadConversionType>

                    castedList.associate {
                        it.mimeType to
                            DownloadConversion(
                                target = it.target,
                                compressionLevel = it.compressionLevel,
                                callTimeout = it.callTimeout,
                                connectTimeout = it.connectTimeout,
                                headers = it.headers?.associate { header ->
                                    header.name to header.value
                                },
                            )
                    }
                },
            ),
        description =
            """
            map input mime type to conversion information, or "default" for others
            server.$key."image/webp" = {
              target = "image/jpeg"   # image type to convert to, can also be a url to an external server
              compressionLevel = 0.8  # quality in range [0,1], leave away to use default compression
            }
            """.trimIndent(),
    )
    val downloadConversions: MutableStateFlow<Map<String, DownloadConversion>> by createDownloadConversionsMap(
        protoNumber = 57,
        key = "downloadConversions"
    )

    val jwtAudience: MutableStateFlow<String> by StringSetting(
        protoNumber = 58,
        group = SettingGroup.AUTH,
        privacySafe = true,
        defaultValue = "suwayomi-server-api",
    )

    @Suppress("DEPRECATION")
    val jwtTokenExpiry: MutableStateFlow<Duration> by DurationSetting(
        protoNumber = 66,
        group = SettingGroup.AUTH,
        privacySafe = true,
        defaultValue = 5.minutes,
        min = 0.seconds,
    )

    val jwtRefreshExpiry: MutableStateFlow<Duration> by DurationSetting(
        protoNumber = 67,
        group = SettingGroup.AUTH,
        privacySafe = true,
        defaultValue = 60.days,
        min = 0.seconds,
    )

    val databaseType: MutableStateFlow<DatabaseType> by EnumSetting(
        protoNumber = 69,
        group = SettingGroup.DATABASE,
        privacySafe = true,
        defaultValue = DatabaseType.H2,
        enumClass = DatabaseType::class,
        typeInfo = SettingsRegistry.PartialTypeInfo(imports = listOf("suwayomi.tachidesk.graphql.types.DatabaseType")),
        excludeFromBackup = true,
    )

    val databaseUrl: MutableStateFlow<String> by StringSetting(
        protoNumber = 70,
        group = SettingGroup.DATABASE,
        privacySafe = false,
        defaultValue = "postgresql://localhost:5432/suwayomi",
        excludeFromBackup = true,
    )

    val databaseUsername: MutableStateFlow<String> by StringSetting(
        protoNumber = 71,
        group = SettingGroup.DATABASE,
        privacySafe = false,
        defaultValue = "",
        excludeFromBackup = true,
    )

    val databasePassword: MutableStateFlow<String> by StringSetting(
        protoNumber = 72,
        group = SettingGroup.DATABASE,
        privacySafe = false,
        defaultValue = "",
        excludeFromBackup = true,
    )

    val serveConversions: MutableStateFlow<Map<String, DownloadConversion>> by createDownloadConversionsMap(
        protoNumber = 84,
        key = "serveConversions"
    )

    val useHikariConnectionPool: MutableStateFlow<Boolean> by BooleanSetting(
        protoNumber = 85,
        group = SettingGroup.DATABASE,
        privacySafe = true,
        defaultValue = true,
        excludeFromBackup = true,
        description = "Use Hikari Connection Pool to connect to the database.",
    )

    val extensionStores: MutableStateFlow<List<String>> by ListSetting<String>(
        protoNumber = 97,
        group = SettingGroup.EXTENSION,
        privacySafe = false,
        defaultValue = emptyList(),
        requiresRestart = true,
        itemValidator = { url ->
            if (url.isNotEmpty()) {
                null
            } else {
                "Invalid store URL format"
            }
        },
        itemToValidValue = { url ->
            url.ifEmpty { null }
        },
        typeInfo =
            SettingsRegistry.PartialTypeInfo(
                specificType = "List<String>",
            ),
        description = "List of extension store index URLs",
    )

    /** ****************************************************************** **/
    /**                                                                    **/
    /**                          Renamed settings                          **/
    /**                                                                    **/
    /** ****************************************************************** **/

    @Deprecated("Removed - prefer authUsername", replaceWith = ReplaceWith("authUsername"))
    val basicAuthUsername: MutableStateFlow<String> by MigratedConfigValue(
        protoNumber = 99991,
        group = SettingGroup.AUTH,
        privacySafe = false,
        defaultValue = "",
        deprecated =
            SettingsRegistry.SettingDeprecated.Migrate.ConfigValue(
                replaceWith = "authUsername",
                message = "Removed - prefer authUsername",
                migrateConfigValue = { it.unwrapped() as? String },
            ),
        readMigrated = { authUsername.value },
        setMigrated = { authUsername.value = it },
    )

    @Deprecated("Removed - prefer authPassword", replaceWith = ReplaceWith("authPassword"))
    val basicAuthPassword: MutableStateFlow<String> by MigratedConfigValue(
        protoNumber = 99992,
        group = SettingGroup.AUTH,
        privacySafe = false,
        defaultValue = "",
        deprecated =
            SettingsRegistry.SettingDeprecated.Migrate.ConfigValue(
                replaceWith = "authPassword",
                message = "Removed - prefer authPassword",
                migrateConfigValue = { it.unwrapped() as? String },
            ),
        readMigrated = { authPassword.value },
        setMigrated = { authPassword.value = it },
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    fun <T> subscribeTo(
        flow: Flow<T>,
        onChange: suspend (value: T) -> Unit,
        ignoreInitialValue: Boolean = true,
    ) = subscribeTo(flow, ignoreInitialValue, onChange)

    fun <T> subscribeTo(
        flow: Flow<T>,
        onChange: suspend () -> Unit,
        ignoreInitialValue: Boolean = true,
    ) {
        subscribeTo(flow, { _ -> onChange() }, ignoreInitialValue)
    }

    fun <T> subscribeTo(
        mutableStateFlow: MutableStateFlow<T>,
        onChange: suspend (value: T) -> Unit,
        ignoreInitialValue: Boolean = true,
    ) {
        subscribeTo(mutableStateFlow.asStateFlow(), onChange, ignoreInitialValue)
    }

    fun <T> subscribeTo(
        mutableStateFlow: MutableStateFlow<T>,
        onChange: suspend () -> Unit,
        ignoreInitialValue: Boolean = true,
    ) {
        subscribeTo(mutableStateFlow.asStateFlow(), { _ -> onChange() }, ignoreInitialValue)
    }

    companion object {
        fun register(getConfig: () -> Config) =
            ServerConfig {
                getConfig().getConfig(
                    SERVER_CONFIG_MODULE_NAME,
                )
            }
    }
}
