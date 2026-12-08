package com.pawapava.kotonoha

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.pawapava.kotonoha.core.Http
import com.pawapava.kotonoha.core.Prefs
import com.pawapava.kotonoha.core.HistoryStore
import com.pawapava.kotonoha.core.youtube.YouTube
import com.pawapava.kotonoha.study.StudyPrefs
import com.pawapava.kotonoha.study.WordStore
import com.pawapava.kotonoha.study.lang.DictDb
import com.pawapava.kotonoha.study.lang.StudyLanguages
import com.pawapava.kotonoha.study.lang.ja.JapaneseAnalyzer
import com.pawapava.kotonoha.study.tts.DubEngine
import com.pawapava.kotonoha.study.tts.Speech
import com.pawapava.kotonoha.study.tts.VoiceLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

class KotonohaApp : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this, StudyPrefs.defaults)
        DictDb.appContext = this
        VoiceLog.init(this)
        WordStore.init(this)
        HistoryStore.init(this)
        Speech.init(this)
        DubEngine.init(this)
        YouTube.init()
        cacheDir.listFiles { f: File -> f.name.startsWith("dub-") && f.name.endsWith(".wav") }?.forEach { it.delete() }
        // Dictionaries are copied out of the APK and the tokenizer loads its dictionary once, in the
        // background, so the first subtitle line does not wait for them.
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            val lang = StudyLanguages.selected
            lang.lookup(lang.sample, 1)
            if (lang.id == "ja") JapaneseAnalyzer.warmUp()
            lang.analyze(lang.sample)
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { Http.client })) }
            .build()
}
