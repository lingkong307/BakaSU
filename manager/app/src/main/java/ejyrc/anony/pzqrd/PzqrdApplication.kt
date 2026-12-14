package ejyrc.anony.pzqrd

import android.app.Application
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import ejyrc.anony.pzqrd.di.appModules
import ejyrc.anony.pzqrd.domain.usecase.InitializeApplicationUseCase
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.core.context.startKoin

class PzqrdApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val processName = getProcessName()
            if (processName.endsWith("CoreService")) {
                // avoid loading unnecessary thing when starting CoreService
                return
            }
        }

        val koin = startKoin {
            androidLogger()
            androidContext(this@PzqrdApplication)
            modules(appModules)
        }.koin
        runBlocking(Dispatchers.IO) {
            koin.get<InitializeApplicationUseCase>()()
        }
    }
}
