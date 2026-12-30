package com.carlosivars.financias.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.SecureRandom

/** Clave aleatoria de la base de datos, guardada cifrada con una clave del Android Keystore. */
object DatabaseKey {

    private const val PREFS = "financias_db_key"
    private const val KEY = "passphrase"

    fun getOrCreate(context: Context): String {
        val prefs = EncryptedSharedPreferences.create(
            context,
            PREFS,
            MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
        prefs.getString(KEY, null)?.let { return it }

        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val passphrase = bytes.joinToString("") { "%02x".format(it) }
        // commit y no apply: la clave tiene que estar en disco antes de cifrar nada con ella.
        check(prefs.edit().putString(KEY, passphrase).commit()) { "No se pudo guardar la clave" }
        return passphrase
    }
}
