package app.liora.android

import android.app.Application
import app.liora.android.di.ProcessScope
import app.liora.android.di.appModule
import app.liora.android.health.HealthConnectActivityScreens
import app.liora.android.health.HealthConnectScreensFactory
import app.liora.android.health.HealthTriggers
import app.liora.android.sync.CloudConsentFactory
import app.liora.android.sync.DriveConsent
import app.liora.android.sync.HomeServerActivityScreens
import app.liora.android.sync.HomeServerScreensFactory
import app.liora.android.sync.SyncTriggers
import app.liora.android.sync.WorkSyncScheduler
import app.liora.android.sync.phoneName
import app.liora.android.update.AppUpdater
import app.liora.android.update.UpdateTriggers
import app.liora.android.widget.WidgetUpdater
import app.liora.android.workout.RestAlarmScheduler
import app.liora.android.workout.WorkoutForeground
import app.liora.android.workout.WorkoutNotifications
import app.liora.android.workout.WorkoutNotifier
import app.liora.core.data.AppStartup
import app.liora.core.data.dataModule
import app.liora.core.data.health.HealthStore
import app.liora.core.data.sync.HomeServerPairing
import app.liora.core.data.sync.SyncScheduler
import app.liora.core.data.sync.SyncStoreAccess
import app.liora.core.data.update.ReleaseSource
import app.liora.core.data.update.UpdateInstaller
import app.liora.core.database.androidDatabaseModule
import app.liora.feature.body.bodyModule
import app.liora.feature.exercises.exercisesModule
import app.liora.feature.history.historyModule
import app.liora.feature.logger.loggerModule
import app.liora.feature.progress.progressModule
import app.liora.feature.settings.settingsModule
import app.liora.feature.train.trainModule
import app.liora.feature.walkthrough.walkthroughModule
import app.liora.integration.github.gitHubReleases
import app.liora.integration.healthconnect.HealthConnectStore
import app.liora.sync.gdrive.GoogleDriveAccess
import app.liora.sync.server.homeServerAccess
import kotlinx.coroutines.launch
import org.koin.android.ext.android.get
import org.koin.android.ext.android.getKoin
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.module.Module
import org.koin.dsl.bind
import org.koin.dsl.binds
import org.koin.dsl.module

open class LioraApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@LioraApplication)
            modules(
                databaseModules() + syncModules() + healthModules() + updateModules() +
                    listOf(
                        appModule,
                        dataModule(),
                        trainModule,
                        historyModule,
                        loggerModule,
                        exercisesModule,
                        progressModule,
                        bodyModule,
                        settingsModule,
                        walkthroughModule,
                    ),
            )
        }
        val processScope = get<ProcessScope>()
        processScope.launch { get<AppStartup>().run() }
        // The workout notification and the end-of-rest alarm follow the database for as long as the
        // process lives, whichever screen (if any) is showing.
        WorkoutNotifications.createChannels(this)
        get<WorkoutNotifier>().start(processScope)
        get<RestAlarmScheduler>().start(processScope)
        get<WorkoutForeground>().start(processScope)
        get<SyncTriggers>().start(processScope)
        get<HealthTriggers>().start(processScope)
        get<WidgetUpdater>().start(processScope)
        get<UpdateTriggers>().start(processScope)
        getKoin().getOrNull<AppUpdater>()?.start()
    }

    /** Where the database lives. Tests swap in an in-memory database. */
    protected open fun databaseModules(): List<Module> = listOf(androidDatabaseModule)

    /** Syncing with the home server and Google Drive in the background. Tests swap in stores in memory. */
    protected open fun syncModules(): List<Module> =
        listOf(
            module {
                single<SyncScheduler> { WorkSyncScheduler(androidContext()) }
                single { GoogleDriveAccess(androidContext()) } bind SyncStoreAccess::class
                single { CloudConsentFactory { activity -> DriveConsent(activity, get()) } }
                single {
                    homeServerAccess(get(), get()) { phoneName(androidContext()) }
                } binds arrayOf(SyncStoreAccess::class, HomeServerPairing::class)
                single { HomeServerScreensFactory { activity -> HomeServerActivityScreens(activity) } }
            },
        )

    /** Updates from GitHub, which the release build looks for and installs. Tests swap in fakes. */
    protected open fun updateModules(): List<Module> =
        listOf(
            module {
                single { gitHubReleases(BuildConfig.GITHUB_REPO) } bind ReleaseSource::class
                single { AppUpdater(androidContext(), get<ProcessScope>(), get()) } bind UpdateInstaller::class
            },
        )

    /** Health Connect on this phone. Tests swap in one in memory. */
    protected open fun healthModules(): List<Module> =
        listOf(
            module {
                single<HealthStore> { HealthConnectStore(androidContext()) }
                single { HealthConnectScreensFactory { activity -> HealthConnectActivityScreens(activity) } }
            },
        )
}
