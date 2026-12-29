package com.kineticafeel.shortdrama.data.net

import android.content.Context
import java.util.UUID

/** Installation identity, independent of app language and advertising identifiers. */
object DramaIdentity {
    @Volatile private var id: String? = null
    fun current(): String? = id

    @Synchronized
    fun initialize(context: Context) {
        if (id != null) return
        val prefs = context.applicationContext.getSharedPreferences("drama_identity", Context.MODE_PRIVATE)
        val stored = prefs.getString("external_id", null)?.takeIf { it.isNotBlank() }
        if (stored != null) { id = stored; return }
        val created = UUID.randomUUID().toString()
        check(prefs.edit().putString("external_id", created).commit()) { "Could not persist drama identity" }
        id = created
    }
}
