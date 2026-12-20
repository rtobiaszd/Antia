package com.example

import android.app.Application
import android.util.Log
import com.google.firebase.FirebaseApp

class ShieldApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        try {
            // Inicializa com segurança o Firebase sem interromper a execução do aplicativo
            if (FirebaseApp.getApps(this).isEmpty()) {
                FirebaseApp.initializeApp(this)
            }
        } catch (e: Exception) {
            Log.w("ShieldApplication", "FirebaseApp init handled gracefully: ${e.message}")
        }
    }
}
