package ro.ceasvremea.app

import android.app.Application
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Net.init(this)
    }

    companion object {
        /** Background thread pool for network work. */
        val io: ExecutorService = Executors.newFixedThreadPool(3)
    }
}
