package com.z4yraxx.vidaartificial

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import java.io.File

class MainActivity : ComponentActivity() {
    private lateinit var controller: SimController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        controller = SimController(File(filesDir, "world.json"))
        setContent { SimApp(controller) }
    }

    override fun onStop() {
        super.onStop()
        controller.save()
    }
}
