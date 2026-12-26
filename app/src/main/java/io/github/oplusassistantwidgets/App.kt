package io.github.oplusassistantwidgets

import android.app.Application
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import java.util.concurrent.CopyOnWriteArraySet

class App : Application(), XposedServiceHelper.OnServiceListener {
    interface ServiceStateListener {
        fun onServiceStateChanged(service: XposedService?)
    }

    companion object {
        @Volatile
        var mService: XposedService? = null
            private set

        private val serviceStateListeners = CopyOnWriteArraySet<ServiceStateListener>()

        fun addServiceStateListener(listener: ServiceStateListener, notifyImmediately: Boolean) {
            serviceStateListeners.add(listener)
            if (notifyImmediately) {
                listener.onServiceStateChanged(mService)
            }
        }

        fun removeServiceStateListener(listener: ServiceStateListener) {
            serviceStateListeners.remove(listener)
        }
    }

    override fun onCreate() {
        super.onCreate()
        XposedServiceHelper.registerListener(this)
    }

    override fun onServiceBind(service: XposedService) {
        mService = service
        for (listener in serviceStateListeners) {
            listener.onServiceStateChanged(service)
        }
    }

    override fun onServiceDied(service: XposedService) {
        if (mService === service) {
            mService = null
        }
        for (listener in serviceStateListeners) {
            listener.onServiceStateChanged(mService)
        }
    }
}
