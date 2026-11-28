package com.negil.tasker

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.negil.tasker.ui.TaskerApp
import com.negil.tasker.widget.WidgetOpenRequests

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WidgetOpenRequests.submit(intent)
        setContent {
            TaskerApp()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        WidgetOpenRequests.submit(intent)
    }
}
