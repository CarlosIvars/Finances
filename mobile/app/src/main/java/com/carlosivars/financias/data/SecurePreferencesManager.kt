package com.carlosivars.financias.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class SecurePreferencesManager(context: Context) {

    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val sharedPreferences: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        "financias_secure_prefs",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    var isCloudSyncEnabled: Boolean
        get() = sharedPreferences.getBoolean(KEY_CLOUD_SYNC_ENABLED, false)
        set(value) = sharedPreferences.edit().putBoolean(KEY_CLOUD_SYNC_ENABLED, value).apply()

    var cloudServerUrl: String
        get() = sharedPreferences.getString(KEY_CLOUD_SERVER_URL, "") ?: ""
        set(value) = sharedPreferences.edit().putString(KEY_CLOUD_SERVER_URL, value).apply()

    var cloudAuthToken: String
        get() = sharedPreferences.getString(KEY_CLOUD_AUTH_TOKEN, "") ?: ""
        set(value) = sharedPreferences.edit().putString(KEY_CLOUD_AUTH_TOKEN, value).apply()

    var cloudFlareClientId: String
        get() = sharedPreferences.getString(KEY_CLOUDFLARE_CLIENT_ID, "") ?: ""
        set(value) = sharedPreferences.edit().putString(KEY_CLOUDFLARE_CLIENT_ID, value).apply()

    var cloudFlareClientSecret: String
        get() = sharedPreferences.getString(KEY_CLOUDFLARE_CLIENT_SECRET, "") ?: ""
        set(value) = sharedPreferences.edit().putString(KEY_CLOUDFLARE_CLIENT_SECRET, value).apply()

    var lastSyncTimestamp: Long
        get() = sharedPreferences.getLong(KEY_LAST_SYNC, 0L)
        set(value) = sharedPreferences.edit().putLong(KEY_LAST_SYNC, value).apply()

    /** Hora del servidor de la última descarga completa. Vacío = descargar todo. */
    var syncSince: String
        get() = sharedPreferences.getString(KEY_SYNC_SINCE, "") ?: ""
        set(value) = sharedPreferences.edit().putString(KEY_SYNC_SINCE, value).apply()

    var cloudRefreshToken: String
        get() = sharedPreferences.getString(KEY_CLOUD_REFRESH_TOKEN, "") ?: ""
        set(value) = sharedPreferences.edit().putString(KEY_CLOUD_REFRESH_TOKEN, value).apply()

    /** Usuario con el que se inició sesión; vacío si se usa un token manual. */
    var cloudUsername: String
        get() = sharedPreferences.getString(KEY_CLOUD_USERNAME, "") ?: ""
        set(value) = sharedPreferences.edit().putString(KEY_CLOUD_USERNAME, value).apply()

    /** Pide el PIN, patrón o huella del teléfono al abrir la app. */
    var isAppLockEnabled: Boolean
        get() = sharedPreferences.getBoolean(KEY_APP_LOCK, false)
        set(value) = sharedPreferences.edit().putBoolean(KEY_APP_LOCK, value).apply()

    val isCloudConfigured: Boolean
        get() = cloudServerUrl.isNotBlank() && cloudAuthToken.isNotBlank()

    var isSabadellTrackerEnabled: Boolean
        get() = sharedPreferences.getBoolean(KEY_SABADELL_ENABLED, true)
        set(value) = sharedPreferences.edit().putBoolean(KEY_SABADELL_ENABLED, value).apply()

    var isBizumTrackerEnabled: Boolean
        get() = sharedPreferences.getBoolean(KEY_BIZUM_ENABLED, true)
        set(value) = sharedPreferences.edit().putBoolean(KEY_BIZUM_ENABLED, value).apply()

    var isWalletTrackerEnabled: Boolean
        get() = sharedPreferences.getBoolean(KEY_WALLET_ENABLED, true)
        set(value) = sharedPreferences.edit().putBoolean(KEY_WALLET_ENABLED, value).apply()

    var geminiApiKey: String
        get() = sharedPreferences.getString(KEY_GEMINI_API_KEY, "") ?: ""
        set(value) = sharedPreferences.edit().putString(KEY_GEMINI_API_KEY, value).apply()

    var isAiCategorizationEnabled: Boolean
        get() = sharedPreferences.getBoolean(KEY_AI_CATEGORIZATION_ENABLED, false)
        set(value) = sharedPreferences.edit().putBoolean(KEY_AI_CATEGORIZATION_ENABLED, value).apply()

    var geminiModel: String
        get() = sharedPreferences.getString(KEY_GEMINI_MODEL, "gemini-3.8-flash") ?: "gemini-3.8-flash"
        set(value) = sharedPreferences.edit().putString(KEY_GEMINI_MODEL, value).apply()

    var appTheme: String
        get() = sharedPreferences.getString(KEY_APP_THEME, "SYSTEM") ?: "SYSTEM"
        set(value) = sharedPreferences.edit().putString(KEY_APP_THEME, value).apply()

    fun getMonitoredPackages(): Set<String> {
        val stored = sharedPreferences.getStringSet(KEY_MONITORED_PACKAGES, null)
        if (stored != null) return stored

        // Migración retrocompatible desde KEY_MONITORED_APPS si existía
        val oldIds = sharedPreferences.getStringSet(KEY_MONITORED_APPS, null)
        if (oldIds != null) {
            val migrated = mutableSetOf<String>()
            for (id in oldIds) {
                val bank = com.carlosivars.financias.model.SupportedBankApp.findById(id)
                if (bank != null) {
                    migrated.add(bank.packageName)
                    migrated.addAll(bank.alternativePackages)
                } else {
                    migrated.add(id)
                }
            }
            return migrated
        }

        // Por defecto: incluye nuestra suite de pruebas y las apps bancarias base conocidas
        return setOf(
            "com.carlosivars.financias",
            "net.inverline.bancosabadell.officelocator.android",
            "com.google.android.apps.walletnfcrel",
            "com.bbva.bbvacontigo",
            "es.santander.apps.android",
            "es.caixabank.mobile.android",
            "com.revolut.revolut"
        )
    }

    fun setMonitoredPackages(packages: Set<String>) {
        sharedPreferences.edit()
            .putStringSet(KEY_MONITORED_PACKAGES, packages)
            .apply()
    }

    fun isPackageMonitored(packageName: String): Boolean {
        val monitored = getMonitoredPackages()
        if (monitored.contains(packageName)) return true
        
        // Comprobar coincidencia con variantes de paquete conocidas
        val app = com.carlosivars.financias.model.SupportedBankApp.findByPackage(packageName)
        if (app != null) {
            if (monitored.contains(app.packageName)) return true
            if (monitored.contains(app.id)) return true
            if (app.alternativePackages.any { monitored.contains(it) }) return true
        }
        return false
    }

    fun setPackageMonitored(packageName: String, enabled: Boolean) {
        val current = getMonitoredPackages().toMutableSet()
        if (enabled) {
            current.add(packageName)
            // Interruptores de versiones anteriores que ya no tienen su propia pantalla.
            if (packageName.contains("sabadell", ignoreCase = true)) isSabadellTrackerEnabled = true
            if (packageName.contains("wallet", ignoreCase = true)) isWalletTrackerEnabled = true
        } else {
            current.remove(packageName)
            // Remover también variantes si es una app conocida
            val app = com.carlosivars.financias.model.SupportedBankApp.findByPackage(packageName)
            if (app != null) {
                current.remove(app.id)
                current.remove(app.packageName)
                current.removeAll(app.alternativePackages)
            }
        }
        setMonitoredPackages(current)
    }

    // Métodos retrocompatibles por ID
    fun getMonitoredAppIds(): Set<String> = getMonitoredPackages()

    fun setMonitoredAppIds(ids: Set<String>) = setMonitoredPackages(ids)

    fun isAppMonitored(appId: String): Boolean = isPackageMonitored(appId)

    fun setAppMonitored(appId: String, enabled: Boolean) = setPackageMonitored(appId, enabled)

    /** Versiones anteriores activaban la IA con una clave incluida en la propia app. */
    init {
        if (!sharedPreferences.getBoolean(KEY_AI_OPT_IN, false)) {
            sharedPreferences.edit()
                .remove(KEY_GEMINI_API_KEY)
                .remove(KEY_AI_CATEGORIZATION_ENABLED)
                .putBoolean(KEY_AI_OPT_IN, true)
                .apply()
        }
    }

    fun clearAccount() {
        sharedPreferences.edit()
            .remove(KEY_CLOUD_AUTH_TOKEN)
            .remove(KEY_CLOUD_REFRESH_TOKEN)
            .remove(KEY_CLOUD_USERNAME)
            .remove(KEY_LAST_SYNC)
            .remove(KEY_SYNC_SINCE)
            .remove(KEY_CLOUD_SYNC_ENABLED)
            .apply()
    }

    /** Borra también direcciones, claves y preferencias. */
    fun clearAll() {
        sharedPreferences.edit().clear().putBoolean(KEY_AI_OPT_IN, true).apply()
    }

    companion object {
        private const val KEY_SYNC_SINCE = "sync_since_server_time"
        private const val KEY_CLOUD_REFRESH_TOKEN = "cloud_refresh_token"
        private const val KEY_CLOUD_USERNAME = "cloud_username"
        private const val KEY_APP_LOCK = "app_lock_enabled"
        private const val KEY_AI_OPT_IN = "ai_opt_in_only"
        private const val KEY_CLOUD_SYNC_ENABLED = "cloud_sync_enabled"
        private const val KEY_CLOUD_SERVER_URL = "cloud_server_url"
        private const val KEY_CLOUD_AUTH_TOKEN = "cloud_auth_token"
        private const val KEY_CLOUDFLARE_CLIENT_ID = "cloudflare_client_id"
        private const val KEY_CLOUDFLARE_CLIENT_SECRET = "cloudflare_client_secret"
        private const val KEY_LAST_SYNC = "last_sync_timestamp"
        private const val KEY_SABADELL_ENABLED = "tracker_sabadell_enabled"
        private const val KEY_BIZUM_ENABLED = "tracker_bizum_enabled"
        private const val KEY_WALLET_ENABLED = "tracker_wallet_enabled"
        private const val KEY_GEMINI_API_KEY = "gemini_api_key"
        private const val KEY_AI_CATEGORIZATION_ENABLED = "ai_categorization_enabled"
        private const val KEY_GEMINI_MODEL = "gemini_model"
        private const val KEY_APP_THEME = "app_theme"
        private const val KEY_MONITORED_APPS = "monitored_apps_collection"
        private const val KEY_MONITORED_PACKAGES = "monitored_packages_collection"
    }
}

