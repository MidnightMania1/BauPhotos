package de.bauphoto

import android.app.Application
import android.content.Context
import de.bauphoto.auth.AuthManager
import de.bauphoto.data.AppDatabase
import de.bauphoto.data.Settings
import de.bauphoto.graph.GraphApi
import de.bauphoto.graph.OkHttpGraphApi
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Manual dependency container (no DI framework). */
class AppContainer(app: Application) {
    val db: AppDatabase = AppDatabase.create(app)
    val settings = Settings(app)
    val auth = AuthManager(app)
    val graph: GraphApi = OkHttpGraphApi(
        tokens = auth,
        http = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .build(),
    )
}

class BauPhotoApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

val Context.container: AppContainer get() = (applicationContext as BauPhotoApp).container
