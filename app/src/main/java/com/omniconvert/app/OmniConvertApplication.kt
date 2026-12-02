package com.omniconvert.app

import android.app.Application
import com.omniconvert.app.data.engine.ConversionCoordinator
import com.omniconvert.app.data.repository.ConversionHistoryRepository
import com.omniconvert.app.data.storage.DocumentFileHelper
import com.omniconvert.app.domain.pipeline.PoiAndroidCompat

class OmniConvertContainer(application: Application) {
    val fileHelper: DocumentFileHelper by lazy { DocumentFileHelper(application) }
    val historyRepository: ConversionHistoryRepository by lazy { ConversionHistoryRepository(application) }
    val conversionCoordinator: ConversionCoordinator by lazy {
        ConversionCoordinator(
            context = application,
            fileHelper = fileHelper,
            historyRepository = historyRepository
        )
    }
}

class OmniConvertApplication : Application() {
    lateinit var container: OmniConvertContainer
        private set

    override fun onCreate() {
        super.onCreate()
        PoiAndroidCompat.ensureConfigured()
        container = OmniConvertContainer(this)
    }
}
