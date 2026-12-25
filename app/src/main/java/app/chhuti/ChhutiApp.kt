package app.chhuti

import android.app.Application

class ChhutiApp : Application() {
    lateinit var catalog: CountryCatalog
        private set

    override fun onCreate() {
        super.onCreate()
        catalog = CountryCatalog(this)
    }
}
