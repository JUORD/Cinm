package com.cinm.enhance

import android.app.Activity
import android.os.Bundle
import android.widget.TextView

class MainActivity : Activity() {
    companion object {
        init { System.loadLibrary("cinm_native") }
    }

    private external fun nativeGetEngineStatus(): String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val status = TextView(this).apply {
            text = "CINM Enhance\n\n${nativeGetEngineStatus()}\n\nVideo analysis engine: not implemented yet"
            textSize = 18f
            setPadding(32, 48, 32, 32)
        }
        setContentView(status)
    }
}
