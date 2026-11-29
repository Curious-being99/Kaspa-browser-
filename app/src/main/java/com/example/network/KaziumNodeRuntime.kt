package com.example.network

import android.content.Context
import com.example.data.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

object KaziumNodeRuntime {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var instance: LocalNodeManager? = null

    fun manager(context: Context): LocalNodeManager {
        return instance ?: synchronized(this) {
            instance ?: LocalNodeManager(
                context.applicationContext,
                AppDatabase.getDatabase(context.applicationContext),
                scope
            ).also { instance = it }
        }
    }
}
