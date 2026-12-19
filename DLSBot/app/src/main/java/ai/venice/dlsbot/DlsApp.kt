package ai.venice.dlsbot

import android.app.Application
import android.util.Log
import org.opencv.android.OpenCVLoader

class DlsApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (!OpenCVLoader.initLocal()) Log.e("DlsApp", "OpenCV initLocal THẤT BẠI")
    }
}