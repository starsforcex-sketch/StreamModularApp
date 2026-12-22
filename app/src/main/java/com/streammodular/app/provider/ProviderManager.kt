package com.streammodular.app.provider

import android.content.Context
import com.streammodular.app.model.CatalogSection
import com.streammodular.app.model.ModuleType
import com.streammodular.app.model.UrlModuleConfig
import com.streammodular.app.scanner.UrlScanner
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

class ProviderManager(
    context: Context,
    val scanner: UrlScanner = UrlScanner()
) {
    private val prefs = context.getSharedPreferences("stream_modular_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val demoProvider = DemoPublicCatalogProvider()

    private val modules = mutableListOf<UrlModuleConfig>()

    init {
        loadModules()
    }

    private fun loadModules() {
        modules.clear()
        val raw = prefs.getString("url_modules_json", null)
        if (!raw.isNullOrBlank()) {
            runCatching {
                val saved = json.decodeFromString<List<UrlModuleConfig>>(raw)
                modules.addAll(saved)
            }
        }
        if (modules.none { it.id == demoProvider.config.id }) {
            modules.add(0, demoProvider.config)
            saveModules()
        }
    }

    private fun saveModules() {
        prefs.edit()
            .putString("url_modules_json", json.encodeToString(modules))
            .apply()
    }

    fun getAllModules(): List<UrlModuleConfig> = modules.toList()

    fun addModule(
        name: String,
        baseUrl: String,
        catalogPath: String = "",
        moduleType: ModuleType = ModuleType.HTML_AUTO,
        itemSelector: String = "",
        titleSelector: String = "",
        linkSelector: String = "",
        imageSelector: String = ""
    ): UrlModuleConfig {
        val normalizedBase = if (baseUrl.startsWith("http://") || baseUrl.startsWith("https://")) {
            baseUrl.trim()
        } else {
            "https://${baseUrl.trim()}"
        }
        val config = UrlModuleConfig(
            id = "mod_${UUID.randomUUID().toString().take(8)}",
            name = name.trim().ifBlank { normalizedBase },
            baseUrl = normalizedBase,
            catalogPath = catalogPath.trim(),
            moduleType = moduleType,
            itemSelector = itemSelector.trim(),
            titleSelector = titleSelector.trim(),
            linkSelector = linkSelector.trim(),
            imageSelector = imageSelector.trim(),
            enabled = true,
            isBuiltIn = false
        )
        modules.add(config)
        saveModules()
        return config
    }

    fun toggleModule(id: String) {
        val index = modules.indexOfFirst { it.id == id }
        if (index != -1) {
            modules[index] = modules[index].copy(enabled = !modules[index].enabled)
            saveModules()
        }
    }

    fun removeModule(id: String) {
        modules.removeAll { it.id == id && !it.isBuiltIn }
        saveModules()
    }

    fun getProvider(providerId: String): StreamProvider {
        if (providerId == demoProvider.config.id) return demoProvider
        val config = modules.firstOrNull { it.id == providerId }
        return if (config != null) {
            DynamicUrlProvider(config, scanner)
        } else {
            DynamicUrlProvider(
                UrlModuleConfig(
                    id = "universal",
                    name = "Universal URL",
                    baseUrl = ""
                ),
                scanner
            )
        }
    }

    suspend fun loadAllCatalogs(): List<CatalogSection> = coroutineScope {
        val active = modules.filter { it.enabled }
        active.map { config ->
            async {
                runCatching {
                    getProvider(config.id).loadCatalog()
                }.getOrDefault(emptyList())
            }
        }.awaitAll().flatten()
    }
}
