package com.researchradar.app

import android.app.Application
import com.researchradar.app.sync.Notifier
import com.researchradar.app.sync.Repository
import com.researchradar.app.sync.SyncWorker

class RadarApp : Application() {
    val repository: Repository by lazy { Repository(this) }

    override fun onCreate() {
        super.onCreate()
        Lang.choice = Language.of(repository.settings.language)
        Notifier.createChannel(this)
        SyncWorker.schedule(this, repository.settings.autoSync, repository.settings.wifiOnly)
    }
}
