package app.chhuti

import android.app.Application

class ChhutiApp : Application() {
    lateinit var store: TripStore
        private set
    lateinit var catalog: CountryCatalog
        private set

    override fun onCreate() {
        super.onCreate()
        store = TripStore(this)
        catalog = CountryCatalog(this)
    }
}
